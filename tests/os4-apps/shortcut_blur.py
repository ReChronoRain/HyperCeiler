"""在隔离环境调用锁屏快捷按钮的生产回调，验证单侧更新与旧接口。"""
from pathlib import Path
import os
import shutil
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
source = root / "library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui/plugin/aod/AodBlurButton.kt"
compiler = os.getenv("KOTLINC") or shutil.which("kotlinc")
if not compiler:
    raise SystemExit("请安装 Kotlin 编译器并设置 KOTLINC")
samples={
'View':'''package android.view
open class View
''',
'Image':'''package android.widget
class ImageView:android.view.View() {var drawable:Any?=null;var background:Any?=null;var blurs=0}
''',
'Prefs':'''package com.sevtinge.hyperceiler.common.utils
object PrefsBridge {
    fun getBoolean(key:String):Boolean=java.lang.Boolean.getBoolean("material")
    fun getInt(key:String,init:Int)=0
}
''',
'Api':'''package com.sevtinge.hyperceiler.libhook.utils.api
object DeviceHelper {object System {
    fun isHyperOSVersion(value:Float)=value==4f&&!java.lang.Boolean.getBoolean("legacy")
}}
''',
'Buttons':'''package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen
import android.widget.ImageView
object BlurButton {
    var made=0
    fun isTransparencyLow(color:Int)=true
    fun isColorDark(color:Int)=true
    fun setNewBackgroundBlur(target:ImageView):Any {made++;return Any()}
    fun addHyBlur(target:ImageView){target.blurs++}
}
''',
'Entity':'''package com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui
class ShortcutEntity(private val target:Any) {
    val drawable get()=(target as Entity).raw
}
data class Entity(val raw:Any?)
''',
'Hook':'''package io.github.lingqiqi5211.ezhooktool.core
fun loadClass(s:String,loader:ClassLoader)=s
class Selector {fun name(n:String){check(n=="updateShortcutView")}}
fun String.findMethod(f:Selector.()->Unit)=Selector().apply(f)
''',
'Callback':'''package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import io.github.lingqiqi5211.ezhooktool.core.Selector
class Trigger(val thisObject:Any,val args:Array<Any?>)
lateinit var onAfter:(Trigger)->Unit
fun Selector.createAfterHook(callback:(Trigger)->Unit){onAfter=callback}
class PairViews{
    val left=android.widget.ImageView()
    val right=android.widget.ImageView()
    var dark=false
    var missingLeft=false
    var rightReads=0
}
@Suppress("UNCHECKED_CAST")
fun <T> Any.getObjectFieldAs(name:String):T{
    this as PairViews
    return when(name){"shortcutViewLeft"->left;"shortcutViewRight"->right;else->error("字段")} as T
}
fun <T> Any.getObjectFieldOrNullAs(name:String):T? {
    this as PairViews
    if (name=="shortcutViewLeft" && missingLeft) return null
    if (name=="shortcutViewRight") rightReads++
    return getObjectFieldAs<T>(name)
}
fun Any.setBooleanField(name:String,flag:Boolean){check(name=="isBottomIconRectIsDeep");(this as PairViews).dark=flag}
''',
'Cases':'''import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.BlurButton
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.aod.AodBlurButton
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.Entity
import android.view.View
fun main(args:Array<String>){
    val loader=PairViews::class.java.classLoader
    val legacy=java.lang.Boolean.getBoolean("legacy")
    val advanced=java.lang.Boolean.getBoolean("material")
    AodBlurButton.initLoader(loader)
    val c=PairViews();val l=c.left;val r=c.right
    fun update(icon:android.widget.ImageView,shown:Boolean,raw:Boolean=shown) {
        icon.drawable=if(shown)Any()else null
        onAfter(Trigger(c,arrayOf(Entity(if(raw)Any()else null),icon,View())))
    }
    update(l,true);update(r,true)
    check(c.dark)
    val both=legacy
    if(advanced)check(r.blurs+l.blurs==if(both)4 else 2)
    else check(BlurButton.made==if(both)4 else 2)
    val previous=l.background
    println("双侧各自刷新一次，普通背景创建 "+BlurButton.made+"，高级材质设置 "+(l.blurs+r.blurs))
    update(r,false)
    if(advanced)check(l.blurs==if(both)3 else 1)
    else {check(r.background==null);check((l.background===previous)!=both)}
    update(r,false,true)
    if(!advanced)check((r.background!=null)==both)
    if(!both){
        val prior=l.background
        val count=l.blurs
        onAfter(Trigger(c,arrayOf(Entity(null),android.widget.ImageView(),View())))
        onAfter(Trigger(c,arrayOf(Entity(null),null,View())))
        check(l.background===prior&&l.blurs==count)
        onAfter(Trigger(c,arrayOf(Entity(null),l,Any())))
        check(l.background===prior&&l.blurs==count)
        update(r,true);val right=r.background;val n=r.blurs
        val calls=c.rightReads
        update(l,false)
        check(r.background===right&&n==r.blurs&&c.rightReads==calls)
        c.missingLeft=true
        update(r,true)
        check(if(advanced)r.blurs==n+1 else r.background!==right)
        c.missingLeft=false
    }
    // 厂商旧版单参样式仍按旧规则更新两个图标。
    val n=l.blurs
    onAfter(Trigger(c,arrayOf(Entity(Any()))))
    if(advanced)check(l.blurs==n+1) else check(l.background!=null&&r.background!=null)
    println("通过，旧系统="+legacy+"，高级材质="+advanced)
}
'''
}
with tempfile.TemporaryDirectory() as tmp:
    folder = Path(tmp)
    for name, body in samples.items():
        (folder / (name + '.kt')).write_text(body, 'utf8')
    jar = folder / 'side.jar'
    subprocess.run([compiler, '-jvm-target', '17', '-include-runtime', '-d', jar,
                    source, *folder.glob('*.kt')], check=True)
    for material in ('false', 'true'):
        for legacy in ('false', 'true'):
            subprocess.run(['java', '-Dmaterial=' + material, '-Dlegacy=' + legacy,
                            '-cp', jar, 'CasesKt'], check=True)
print('通过，左右图标独立更新、空图标、错误对象、旧版签名及两种材质。')
