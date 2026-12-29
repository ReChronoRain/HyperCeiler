#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the bottom bar and caption menu callbacks for both MIUI host layouts."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

DEFAULT = Path(__file__).resolve().parents[2] / (
    "library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/"
    "systemui/other/DisableBottomBar.kt"
)

FILES = {
    "View.kt": """package android.view
open class View {
    var alpha=1f
    val queue=mutableListOf<()->Unit>()
    var accept=true
    fun post(task: ()->Unit): Boolean { if(!accept)return false;queue.add(task);return true }
    fun drain(){while(queue.isNotEmpty())queue.removeAt(0)()}
}
""",
    "Base.kt": """package com.sevtinge.hyperceiler.libhook.base
abstract class BaseHook { val classLoader = javaClass.classLoader; abstract fun init() }
""",
    "Sys.kt": """package com.sevtinge.hyperceiler.libhook.utils.api
object DeviceHelper { object System {
    var sdk=37
    fun isMoreAndroidVersion(value: Int)=sdk>=value
} }
""",
    "Lookup.kt": """package io.github.lingqiqi5211.ezhooktool.core
import java.lang.reflect.Field

object Registry {
    var queries=0
    val missing=mutableSetOf<String>()
}
class Method(val owner: String) {
    var method=""
    fun name(s: String) {method=s}
    fun paramCount(n: Int) { check(n == 0) }
}
fun loadClassOrNull(name: String, loader: ClassLoader?): String? {
    check(loader != null)
    return name.takeUnless { it in Registry.missing }
}
fun String.findMethodOrNull(configure: Method.()->Unit)=Method(this).apply(configure)
    .takeUnless { it.method in Registry.missing }
class FieldQuery {
    var key=""
    fun name(name: String){ key=name }
}
fun Class<*>.findFieldOrNull(configure: FieldQuery.()->Unit): Field? {
    val key=FieldQuery().apply(configure).key
    Registry.queries++
    var type: Class<*>? = this
    while(type!=null){
        val field=type.declaredFields.firstOrNull { it.name == key }
        if(field!=null){ field.isAccessible=true;return field }
        type=type.superclass
    }
    return null
}
""",
    "Hooks.kt": """package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import io.github.lingqiqi5211.ezhooktool.core.Method
class Param(val thisObject: Any, val result: Any?=null)
object Hooks {
    val constants=mutableMapOf<String,Any?>()
    val afters=mutableMapOf<String,(Param)->Unit>()
}
fun Method.createHook(block: Hook.()->Unit)=Hook(owner+"."+method).apply(block)
class Hook(private val name: String) {
    fun after(block: (Param)->Unit){Hooks.afters[name]=block}
    fun returnConstant(x: Any?){Hooks.constants[name]=x}
}
""",
    "Case.kt": """package com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration
import android.view.View
import io.github.lingqiqi5211.ezhooktool.core.Registry
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.DisableBottomBar
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.RemoveMiuiMultiWinSwitch
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System

open class MiuiDecorationRootViewHost(var mRootView: View?)
class MiuiDecorationBottomViewHost(view: View?): MiuiDecorationRootViewHost(view)
class Legacy(private val mMiuiDecorationBottomView: View, other: View): MiuiDecorationRootViewHost(other)
class MiuiDecorationBottomView: View()
class MiuiDecorationDotView: View()
open class Base(var mWindowingMode: Int, val mMiuiDecorationRootViewHost: Any?)
class Bottom(mode: Int, host: Any?): Base(mode,host)

fun main(){
    val base="com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor."
    DisableBottomBar.init()
    check(Hooks.constants==mapOf(base+"decoration.MiuiDecorationInfo.getFreeformBottomCaptionHeight" to 0))
    val callback=Hooks.afters.getValue(base+"decoration.MiuiDecorationBottom.getBottomCaptionHeight")
    fun hit(host: Any?, mode: Int=5){callback(Param(Bottom(mode,host)))}
    val created=Hooks.afters.getValue(base+"decoration.MiuiDecorationBottomViewHost.createRootView")
    val late=MiuiDecorationBottomViewHost(null)
    val sibling=MiuiDecorationBottomViewHost(null)
    hit(late)
    hit(sibling,6)
    val firstRoot=MiuiDecorationBottomView()
    created(Param(late,firstRoot))
    // Real shell publishes mRootView only after createRootView returns.
    late.mRootView=firstRoot
    check(firstRoot.alpha==0f){"initial freeform root must be transparent before first layout"}
    repeat(41){ hit(late) }
    check(firstRoot.queue.isEmpty()){"redundant post after async root creation"}
    val untracked=MiuiDecorationBottomView()
    created(Param(MiuiDecorationBottomViewHost(null),untracked))
    created(Param(late,null))
    check(untracked.alpha==1f && untracked.queue.isEmpty())
    val outside=MiuiDecorationBottomView()
    created(Param(sibling,outside))
    check(outside.alpha==1f)
    val unrelatedDot=MiuiDecorationDotView()
    created(Param(late,unrelatedDot))
    check(unrelatedDot.alpha==1f)
    hit(late,1)
    firstRoot.drain()
    check(firstRoot.alpha==1f)
    late.mRootView=null
    hit(late,5)
    hit(late,1)
    val switched=MiuiDecorationBottomView()
    created(Param(late,switched))
    check(switched.alpha==1f)
    val legacy=View()
    val current=MiuiDecorationBottomView()
    hit(Legacy(legacy,current))
    legacy.drain()
    check(legacy.alpha==0f && current.queue.isEmpty())
    val dot=MiuiDecorationDotView()
    hit(MiuiDecorationBottomViewHost(dot))
    hit(MiuiDecorationBottomViewHost(null))
    hit(null)
    check(dot.queue.isEmpty())
    val host=MiuiDecorationBottomViewHost(current)
    repeat(20){hit(host)}
    check(current.queue.size==1){"expected one queued operation on OS4 bottom root"}
    current.drain()
    check(current.alpha==0f)
    hit(host,1)
    current.drain()
    check(current.alpha==1f)
    val rebuilt=MiuiDecorationBottomView()
    hit(MiuiDecorationBottomViewHost(rebuilt))
    rebuilt.drain()
    check(rebuilt.alpha==0f && current.alpha==1f)
    val other=MiuiDecorationBottomView()
    val queryCount=Registry.queries
    val repeated=MiuiDecorationBottomViewHost(other)
    repeat(41){ hit(repeated, if (it % 2 == 0) 5 else 1) }
    check(Registry.queries==queryCount)
    check(other.queue.size==1)
    other.drain()
    check(other.alpha==0f)
    val replacement=MiuiDecorationBottomView()
    repeated.mRootView=replacement
    replacement.accept=false
    hit(repeated)
    check(replacement.queue.isEmpty())
    replacement.accept=true
    hit(repeated)
    replacement.drain()
    check(replacement.alpha==0f)
    hit(repeated,6)
    replacement.drain()
    check(replacement.alpha==1f)
    for (name in listOf(base+"decoration.MiuiDecorationInfo","getFreeformBottomCaptionHeight")){
        Hooks.afters.clear()
        Hooks.constants.clear()
        Registry.missing.add(name)
        DisableBottomBar.init()
        check(Hooks.afters.size==2 && Hooks.constants.isEmpty())
        Registry.missing.clear()
    }
    Hooks.afters.clear()
    Hooks.constants.clear()
    for (missing in listOf("createRootView",base+"decoration.MiuiDecorationBottomViewHost")){
        Registry.missing.add(missing)
        DisableBottomBar.init()
        check(Hooks.constants.size==1 && Hooks.afters.size==1)
        val fallback=View()
        Hooks.afters.values.single()(Param(Bottom(5,Legacy(fallback,View()))))
        fallback.drain()
        check(fallback.alpha==0f)
        Registry.missing.clear()
        Hooks.afters.clear()
        Hooks.constants.clear()
    }
    Hooks.afters.clear()
    Hooks.constants.clear()
    Registry.missing.add("getBottomCaptionHeight")
    DisableBottomBar.init()
    check(Hooks.constants.size==1 && Hooks.afters.isEmpty())
    Registry.missing.clear()
    Hooks.afters.clear()
    Hooks.constants.clear()
    System.sdk=35
    DisableBottomBar.init()
    check(Hooks.afters.isEmpty())
    check(Hooks.constants==mapOf(base+"MiuiBottomDecoration.createBottomCaption" to null))
    Hooks.constants.clear()
    RemoveMiuiMultiWinSwitch.init()
    check(Hooks.constants==mapOf(base+"MiuiBaseWindowDecoration.shouldHideCaption" to true))
    System.sdk=37
    Hooks.constants.clear()
    Registry.missing.add("createHandleMenu")
    RemoveMiuiMultiWinSwitch.init()
    check(Hooks.constants.isEmpty())
    Registry.missing.clear()
    RemoveMiuiMultiWinSwitch.init()
    check(Hooks.constants==mapOf(base+"decoration.MiuiDecorationDot.createHandleMenu" to null))
    println("PASS legacy, OS4 root, delayed creation, no redundant post, unrelated dot, missing, coalescing, mode 5 to 1, replacement, post failure, 41 callbacks, missing getter, SDK 35, both menu routes")
}
""",
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", nargs="?", type=Path, default=DEFAULT)
    parser.add_argument("--kotlin-lib", type=Path)
    args = parser.parse_args()
    source = args.source.resolve(strict=True)
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        for name, body in FILES.items():
            (root/name).write_text(body, encoding="utf8")
        jar = root / "test.jar"
        if args.kotlin_lib:
            lib = args.kotlin_lib.resolve(strict=True)
            stdlib = next(lib.glob("kotlin-stdlib-[0-9]*.jar"))
            compiler = ["java", "-cp", str(lib / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                        "-no-reflect", "-no-stdlib", "-classpath", str(stdlib)]
            main_class = "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.CaseKt"
            run = ["java", "-cp", str(jar) + os.pathsep + str(stdlib), main_class]
        else:
            compiler = [os.environ.get("KOTLINC", "kotlinc"), "-include-runtime"]
            run = ["java", "-jar", jar]
        subprocess.run([*compiler, "-nowarn", "-jvm-target", "17", source, source.with_name("RemoveMiuiMultiWinSwitch.kt"), *FILES, "-d", jar], cwd=root, check=True)
        subprocess.run(run, cwd=root, check=True)


if __name__ == "__main__":
    main()
