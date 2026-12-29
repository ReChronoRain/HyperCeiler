"""在隔离进程执行灵动提示和录屏规则。系统接收器与媒体查询均使用人工样本。"""
import os
import shutil
import sqlite3
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RULES = ROOT / "library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules"
TARGETS = [RULES / "systemui/statusbar/island/HideStrongToast.kt", RULES / "screenrecorder/SaveToMovies.kt"]
BRIDGE = {
    "Base": """package com.sevtinge.hyperceiler.libhook.base
open class BaseHook {
    open fun init() {}
    fun findClassIfExists(name: String): Class<*>? {
        check(name=="com.android.systemui.devicenotification.listener.DeviceNotificationListenerImpl")
        return current
    }
    companion object { var current:Class<*>?=null }
}
""",
    "Mode": """package com.sevtinge.hyperceiler.libhook.utils.api
object DeviceHelper { object System {
    var modern=true
    fun isMoreHyperOSVersion(key:Float)=modern && key==4f
}}
""",
    "Old": """package com.sevtinge.hyperceiler.libhook.utils.hookapi
object LazyClass { var NewStrongToast:Class<*>?=null }
""",
    "Selector": """package io.github.lingqiqi5211.ezhooktool.core
class Selector { lateinit var value:String
    fun name(n:String) { value=n }
}
fun Class<*>.findMethod(f:Selector.()->Unit)=getDeclaredMethod(Selector().apply(f).value)
""",
    "Bridge": """package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import java.lang.reflect.Method
class Args(val args:Array<Any?>, val thisObject:Any?=null, val isSkipped:Boolean=false) {
    var result:Any?=Unit
}
val hooks=mutableMapOf<String,(Args)->Unit>()
fun Method.createBeforeHook(f:(Args)->Unit) { check(hooks.put(name,f)==null) }
fun Method.createAfterHook(f:(Args)->Unit) { check(hooks.put(name,f)==null) }
fun Class<*>.setStaticObjectField(key:String,value:Any) {
    check(this==android.os.Environment::class.java && key=="DIRECTORY_DCIM" && value=="Movies")
}
""",
}
STUBS = {
    "Os": """package android.os
class Environment
class Bundle {
    val items=mutableMapOf<String, String>()
    var reads=0
    var broken=false
    fun getString(k:String):String? { reads++;check(!broken);return items[k] }
}
""",
    "View": """package android.view
open class View { var visibility=0; companion object {const val GONE=8} }
""",
    "Uri": """package android.net
class Uri
""",
    "Media": """package android.provider
object MediaStore { object Video { object Media {val EXTERNAL_CONTENT_URI=android.net.Uri()} } }
""",
    "Content": """package android.content
class ContentValues { fun put(key:String, value:String?) {} }
class ContentResolver {
    fun query(uri:android.net.Uri,columns:Array<String>?,where:String?,params:Array<String>?,order:String?) {}
}
""",
    "Cases": """import android.net.Uri
import android.os.Bundle
import android.view.View
import android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System
import com.sevtinge.hyperceiler.libhook.utils.hookapi.LazyClass
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.island.HideStrongToast
import com.sevtinge.hyperceiler.libhook.rules.screenrecorder.SaveToMovies
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*
class Receiver {fun setStatus(code:Int, name:String, b:Bundle) {}}
class Other {fun setStatus(code:Int, name:String, b:Bundle)=true}
class Static {companion object {@JvmStatic fun setStatus(code:Int, name:String, b:Bundle) {}}}
class Legacy:View() {fun onAttachedToWindow() {}}
fun main() {
    for(type in listOf(null,String::class.java,Other::class.java,Static::class.java)) {
        BaseHook.current=type
        HideStrongToast.init()
        check(hooks.isEmpty())
    }
    BaseHook.current=Receiver::class.java
    LazyClass.NewStrongToast=Legacy::class.java
    HideStrongToast.init()
    check(hooks.keys==setOf("setStatus"))
    val action="strong_toast_action"
    val b=Bundle()
    fun hidden(a:Any?=action, data:Any?=b, skip:Boolean=false):Boolean {
        val event=Args(arrayOf(0,a,data),Receiver(),skip)
        hooks.getValue("setStatus")(event)
        return event.result==null
    }
    check(!hidden(null) && !hidden("其他") && !hidden(skip=true) && b.reads==0)
    check(!hidden(data=null) && !hidden(data="错误类型") && !hidden())
    b.items["notifyId"]="vol_island_notify"
    b.items["status_bar_strong_toast"]="show_custom_strong_toast"
    b.items["param"]="旧格式"
    for(value in listOf("", "   ")) { b.items["island_param"]=value;check(!hidden()) }
    b.items["island_param"]="{}"
    val expected=b.items.toMap()
    repeat(1000) {check(hidden() && b.items==expected)}
    for(key in listOf("notifyId","status_bar_strong_toast")) {
        b.items[key]="其他"
        check(!hidden())
        b.items[key]=expected.getValue(key)
    }
    b.broken=true
    check(!hidden())
    SaveToMovies.init()
    fun put(k:Any?,v:Any?):Any? {
        val event=Args(arrayOf(k,v))
        hooks.getValue("put")(event)
        return event.args[1]
    }
    for((input,output) in listOf(
        "DCIM" to "Movies", "DCIM/ScreenRecorder" to "Movies/ScreenRecorder",
        "DCIM/DCIM/录像/" to "Movies/DCIM/录像/"
    )) check(put("relative_path",input)==output)
    for(v in listOf(null,1,"Movies/ScreenRecorder","MyDCIM/","Pictures/Screenshots","foo/DCIM","")) {
        check(put("relative_path",v)===v)
    }
    check(put("其他","DCIM")=="DCIM" && put(null,"DCIM")=="DCIM")
    val selection="is_pending=0 AND _data LIKE '%/DCIM/ScreenRecorder/%' "
    fun query(uri:Any?=EXTERNAL_CONTENT_URI, projection:Any?=arrayOf("_id"),where:Any?=selection,
              params:Any?=null,order:String?=null):Any? {
        val e=Args(arrayOf(uri,projection,where,params,order))
        hooks.getValue("query")(e)
        return e.args[2]
    }
    check(query(Uri())==selection && query(projection=arrayOf("_data"))==selection)
    check(query(params=arrayOf("1"))==selection && query(order="_id")==selection)
    check(query(where=null)==null && query(where="其他")=="其他" && query(projection=null)==selection)
    println(query())
    hooks.clear()
    System.modern=false
    SaveToMovies.init()
    HideStrongToast.init()
    check(hooks.keys==setOf("put","onAttachedToWindow"))
    val old=Legacy()
    repeat(10) { hooks.getValue("onAttachedToWindow")(Args(emptyArray(),old)) }
    check(old.visibility==View.GONE)
}
""",
}


def main():
    compiler = os.getenv("KOTLINC") or shutil.which("kotlinc")
    if not compiler:
        raise SystemExit("需安装 Kotlin 编译器或设置 KOTLINC")
    with tempfile.TemporaryDirectory() as where:
        folder = Path(where)
        for key, value in {**BRIDGE, **STUBS}.items():
            (folder / (key + ".kt")).write_text(value, encoding="utf8")
        jar = folder / "cases.jar"
        subprocess.run([compiler, "-jvm-target", "17", "-include-runtime", "-d", jar,
                        *TARGETS, *folder.glob("*.kt")], check=True)
        clause = subprocess.check_output(["java", "-cp", jar, "CasesKt"], text=True).strip()
    db = sqlite3.connect(":memory:")
    try:
        db.execute("CREATE TABLE clips (_data TEXT, is_pending INTEGER)")
        db.executemany("INSERT INTO clips VALUES (?,?)", [
            ("/test/" + path + "/a.mp4", pending) for pending in (0, 1)
            for path in ("DCIM/ScreenRecorder", "Movies/ScreenRecorder", "Pictures/Screenshots",
                         "Movies/ScreenRecorder2", "DCIM/Camera")
        ])
        assert db.execute("SELECT rowid FROM clips WHERE " + clause + " ORDER BY rowid").fetchall() == [(1,), (2,)]
    finally:
        db.close()
    print("通过，强提醒接收器签名、旧版独立视图、提示分类、录屏相对路径与已完成录像筛选。")


if __name__ == "__main__":
    main()
