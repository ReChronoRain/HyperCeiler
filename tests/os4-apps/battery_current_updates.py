"""模拟窗口附着、失焦和销毁。实际电流刷新类运行在独立虚拟机上，不访问设备。"""
from pathlib import Path
import tempfile,subprocess,os,sys
src=Path(sys.argv[1]) if len(sys.argv)>1 else Path(__file__).resolve().parents[2]/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/securitycenter/battery/ChargeCurrentUpdates.kt'
stubs={
'Loop.kt':r'''package android.os
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
object BatteryManager { const val EXTRA_VOLTAGE="voltage" }
object Looper {
    private val main=Thread.currentThread()
    fun getMainLooper()=this
    fun myLooper()=if(Thread.currentThread()===main)this else null
}
class Handler(val owner:Looper) {
    companion object {
        val q=LinkedBlockingQueue<Runnable>()
        fun runNext(){(q.poll(4,TimeUnit.SECONDS)?:error("未收到刷新")).run()}
    }
    fun post(fn:Runnable)=q.offer(fn)
    fun postDelayed(fn:Runnable,t:Long):Boolean {check(t==1000L);return post(fn)}
    fun removeCallbacks(fn:Runnable){while(q.remove(fn)){}}
}''',
'Voltage.kt':r'''package android.content
abstract class BroadcastReceiver { abstract fun onReceive(context:Context,intent:Intent) }
class Intent(val action:String, private val mv:Int?=null) {
    companion object { const val ACTION_BATTERY_CHANGED="battery" }
    fun getIntExtra(key:String,default:Int):Int {check(key=="voltage");return mv?:default}
}
class IntentFilter(val action:String)
class Context {
    companion object { const val RECEIVER_NOT_EXPORTED=4 }
    var listener:BroadcastReceiver?=null
    var reject=false
    var binds=0
    var unbinds=0
    fun registerReceiver(receiver:BroadcastReceiver,filter:IntentFilter,flags:Int):Intent? {
        require(filter.action=="battery" && flags==4 && listener==null)
        ++binds
        if(reject) throw IllegalArgumentException()
        listener=receiver
        return null
    }
    fun unregisterReceiver(receiver:BroadcastReceiver) {
        check(listener===receiver)
        ++unbinds
        listener=null
    }
    fun voltage(mv:Int?,action:String="battery") { listener!!.onReceive(this,Intent(action,mv)) }
}''',
'View.kt':r'''package android.view
class ViewTreeObserver {
    interface OnWindowFocusChangeListener {fun onWindowFocusChanged(hasFocus:Boolean)}
    val listeners=mutableSetOf<OnWindowFocusChangeListener>()
    var isAlive=true
    fun addOnWindowFocusChangeListener(l:OnWindowFocusChangeListener){check(listeners.add(l))}
    fun removeOnWindowFocusChangeListener(l:OnWindowFocusChangeListener){listeners.remove(l)}
}
class View {
    interface OnAttachStateChangeListener {fun onViewAttachedToWindow(view:View);fun onViewDetachedFromWindow(view:View)}
    val listeners=mutableSetOf<OnAttachStateChangeListener>()
    val context=android.content.Context()
    var isAttachedToWindow=false
    var isShown=true
    var focus=false
    fun hasWindowFocus()=focus
    val viewTreeObserver=ViewTreeObserver()
    fun addOnAttachStateChangeListener(l:OnAttachStateChangeListener){listeners.add(l)}
    fun removeOnAttachStateChangeListener(l:OnAttachStateChangeListener){listeners.remove(l)}
    fun attached(v:Boolean){isAttachedToWindow=v;listeners.toList().forEach{if(v)it.onViewAttachedToWindow(this) else it.onViewDetachedFromWindow(this)}}
    fun focused(v:Boolean){focus=v;viewTreeObserver.listeners.toList().forEach{it.onWindowFocusChanged(v)}}
}''',
'Check.kt':r'''import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.ChargeCurrentUpdates
import android.os.Handler.Companion.runNext
import android.os.Handler.Companion.q
import android.view.View
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
fun main(){
 val main=Thread.currentThread()
 val v=View()
 val ctx=v.context
 val voltages=mutableListOf<Int>()
 var visible=true
 var display=""
 var count=0
 var reads=0
 val entered=CountDownLatch(1)
 val resume=CountDownLatch(1)
 val runner=ChargeCurrentUpdates(v,{check(Thread.currentThread()===main);visible},{
    check(Thread.currentThread()!==main)
    when(++reads){
      1->"276"
      2->"196"
      3->{entered.countDown();check(resume.await(3,TimeUnit.SECONDS));"301"}
      4->error("本次读取失败")
      else->"401"
    }
 },{check(Thread.currentThread()===main);display=it;count++},
 {check(Thread.currentThread()===main);voltages.add(it)})
 runner.start()
 check(q.isEmpty())
 v.attached(true)
 check(q.isEmpty())
 v.focused(true);v.focused(true)
 check(q.size==1)
 check(ctx.binds==0)
 runNext();runNext();check(display=="276")
 val stale=ctx.listener!!
 ctx.voltage(4120);ctx.voltage(4200,"unrelated");ctx.voltage(-1);ctx.voltage(0);ctx.voltage(null)
 runNext();runNext();check(display=="196" && ctx.binds==1)
 ctx.voltage(4110)
 visible=false;ctx.voltage(4105);runNext()
 check(reads==2 && ctx.unbinds==1 && ctx.listener==null && voltages==listOf(4120,4110))
 visible=true;runNext();check(entered.await(3,TimeUnit.SECONDS))
 stale.onReceive(ctx,android.content.Intent("battery",1))
 ctx.voltage(4100)
 check(voltages==listOf(4120,4110,4100))
 v.focused(false);check(ctx.listener==null);v.focused(true);check(q.isEmpty())
 resume.countDown();runNext();check(display=="196")
 runNext();runNext();check(display=="196")
 runNext();runNext();check(display=="401"&&count==3)
 v.focused(false);check(q.isEmpty())
 v.focused(true);v.attached(false);check(q.isEmpty()&&v.viewTreeObserver.listeners.isEmpty())
 v.attached(true);runNext()
 val end=System.nanoTime()+3_000_000_000L
 while(q.isEmpty()&&System.nanoTime()<end)Thread.sleep(1)
 check(!q.isEmpty())
 val late=ctx.listener!!
 Thread{runner.close()}.apply{start();join()}
 late.onReceive(ctx,android.content.Intent("battery",2))
 check(voltages==listOf(4120,4110,4100))
 while(!q.isEmpty())runNext()
 runner.close()
 check(count==3&&v.listeners.isEmpty()&&v.viewTreeObserver.listeners.isEmpty()&&q.isEmpty())
 check(ctx.binds==ctx.unbinds && ctx.listener==null)
 val old=ctx.binds
 ctx.reject=true
 var success=0
 val refused=ChargeCurrentUpdates(v,{true},{"1"},{success++},{error("注册失败时不得投递")})
 refused.start()
 repeat(3){runNext();runNext()}
 refused.close()
 check(ctx.binds==old+1 && ctx.listener==null && q.isEmpty() && success==3)
 println("通过，连续刷新、前后台切换、慢读、读取异常、旧结果失效、重载清理、电压绑定释放、拒绝注册、过期广播及缺失电压。")
}'''
}
with tempfile.TemporaryDirectory() as t:
    d=Path(t)
    for name,s in stubs.items():(d/name).write_text(s,encoding='utf8')
    args=[str(src),*map(str,d.glob('*.kt'))]
    if lib:=os.getenv('KOTLIN_LIB'):
        jar=next(Path(lib).glob('kotlin-stdlib-[0-9]*.jar'))
        subprocess.run(['java','-cp',lib+'/*','org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-jvm-target','17','-no-reflect','-no-stdlib','-cp',str(jar),'-d',str(d),*args],check=True)
        subprocess.run(['java','-cp',str(d)+os.pathsep+str(jar),'CheckKt'],check=True)
    else:
        subprocess.run([os.environ.get('KOTLINC','kotlinc'),*args,'-include-runtime','-d',str(d/'test.jar')],check=True)
        subprocess.run(['java','-jar',str(d/'test.jar')],check=True)
