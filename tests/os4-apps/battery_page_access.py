"""提取实际页面反射入口和差异写入方法，用纯内存宿主验证，不读写任何设备配置。"""
from pathlib import Path
import os, tempfile, subprocess, sys
source=Path(sys.argv[1]) if len(sys.argv)>1 else Path(__file__).resolve().parents[2]/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/securitycenter/battery/MoreBatteryInfoNew.kt'
src=source.read_text(encoding='utf-8')
def section(begin,end):
    i=src.index(begin)
    return src[i:src.index(end,i)]
check=section('    private class PageAccess(', '    @Volatile private var pageAccess')
show=section('    private fun showReading(', '    @Synchronized\n    private fun ensureCurrentUpdates')
kv=section('    private fun resolveVoltageText(', '    private fun resolveTechnologyText')
s=r'''
open class Activity
class FragmentActivity:Activity()
class ChildView:android.view.View()
open class Basic {
    fun getActivity()=FragmentActivity()
    fun getView()=ChildView()
    fun isResumed()=true
}
class Fragment:Basic()
class Legacy { fun getActivity()=FragmentActivity() }
class Wrong {
    fun getView()=android.view.View()
    fun getActivity()=Activity()
    fun isResumed()=1
}
private class Row(var text:String="",var writes:Int=0)
private const val METHOD_GET_TEXT="getText"
private fun Any.callMethod(name:String):String {check(name==METHOD_GET_TEXT);return (this as Row).text}
private fun setPreferenceText(row:Any?,text:String){ (row as Row).text=text;row.writes++}
private const val CAPACITY_EMPTY_TEXT="--"
private val VOLTAGE_PATHS=listOf("first")
private var fallback:Int?=null
private var reads=0
private fun readFirstNumber(paths:List<String>):Int? {reads++;return fallback}
private object BatteryManager { const val EXTRA_VOLTAGE="voltage" }
private class Intent(private val mv:Int){fun getIntExtra(key:String,default:Int):Int{
    check(key=="voltage" && default== -1)
    return mv
}}
''' + check + show + kv + r'''
fun main(){
 val a=PageAccess(Fragment::class.java)
 val f=Fragment()
 check(a.activity.invoke(f) is FragmentActivity && a.view.invoke(f) is ChildView && a.resumed.invoke(f)==true)
 check(runCatching{PageAccess(Legacy::class.java)}.isFailure)
 check(runCatching{PageAccess(Wrong::class.java)}.isFailure)
 val row=Row()
 repeat(10){showReading(row,"4100 mV")}
 check(row.writes==1)
 showReading(row,"4090 mV")
 check(row.writes==2 && row.text=="4090 mV")
 showReading(null,"4095 mV")
 check(resolveVoltageText(Intent(4140))=="4140 mV" && reads==0)
 fallback=4089000
 check(resolveVoltageText(Intent(-1))=="4089 mV"&&reads==1)
 fallback=4070
 check(resolveVoltageText(null)=="4070 mV"&&reads==2)
 fallback=null
 check(resolveVoltageText(Intent(0))=="--"&&reads==3)
 println("通过。继承、协变返回类型、缺失方法、错误签名、相同值跳过、空控件、电压单位与回退。")
}'''
with tempfile.TemporaryDirectory() as td:
    d=Path(td)
    (d/'Check.kt').write_text(s,encoding='utf8')
    (d/'View.kt').write_text('package android.view\nopen class View',encoding='utf8')
    jar=d/'page.jar'
    subprocess.run([os.environ.get('KOTLINC','kotlinc'),'-nowarn',d/'Check.kt',d/'View.kt','-include-runtime','-d',jar],check=True)
    subprocess.run(['java','-jar',jar],check=True)
