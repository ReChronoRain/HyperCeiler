#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Check CCGridForHyperOSKt registration for successive plugin class loaders without a device."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

DEFAULT = Path(__file__).resolve().parents[2] / (
    "library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/"
    "systemui/plugin/systemui/CCGridForHyperOSKt.kt"
)

FILES = {
    "Drawable.kt": """package android.graphics.drawable
open class Drawable { var isolated=false; fun mutate(): Drawable { isolated=true; return this } }
class DrawableWrapper(val drawable: Drawable?): Drawable()
class GradientDrawable: Drawable() { var cornerRadius=0f }
""",
    "Log.kt": """package com.sevtinge.hyperceiler.common.log
object XposedLog { fun e(tag: String, message: String): Nothing = error("$tag $message") }
""",
    "Prefs.kt": """package com.sevtinge.hyperceiler.common.utils
object PrefsBridge {
    var current: Int?=null
    var reads=0
    fun getInt(key: String, default: Int): Int {
        check(key=="system_ui_control_center_rounded_rect_radius" && default==72)
        reads++
        return current ?: default
    }
}
""",
    "Loader.kt": """package io.github.lingqiqi5211.ezhooktool.core
fun loadClass(name: String, loader: ClassLoader) = Class.forName(name, false, loader)
""",
    "Hooks.kt": """package io.github.lingqiqi5211.ezhooktool.xposed.dsl
class Param(val thisObject: Any, val args: Array<Any?>, var result: Any?=null)
val callbacks=mutableMapOf<Pair<Class<*>,String>, (Param)->Any?>()
fun Class<*>.beforeHookMethod(name: String, vararg args: Class<*>, hook: (Param)->Unit) {
    callbacks[this to name]=hook
}
fun Class<*>.afterHookMethod(name: String, vararg args: Class<*>, hook: (Param)->Unit) {
    callbacks[this to name]=hook
}
fun Class<*>.replaceHookMethod(name: String, hook: (Param)->Any?) {
    callbacks[this to name]=hook
}
""",
    "Case.kt": """package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*
import android.graphics.drawable.*
import java.net.URLClassLoader
import java.io.File
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
object QSPluginColors { fun installShape(type: Class<*>) = Unit }
fun verify(view: Any, expected: Float) {
    val type=view.javaClass
    fun call(name: String, p: Param) = callbacks.getValue(type to name)(p)
    val empty=Param(view,emptyArray())
    val actual=call("getCornerRadius", empty)
    check(actual==expected) { "loader ${type.simpleName} expected $expected but got $actual" }
    call("updateCornerRadius",empty)
    check(type.getDeclaredField("_cornerRadius").getFloat(view)==expected)
    for (method in listOf("setEnabledBg","setDisabledBg")) {
        val shape=GradientDrawable()
        val wrapper=DrawableWrapper(shape)
        val p=Param(view,arrayOf(wrapper))
        call(method,p)
        check(p.args[0]===wrapper && shape.isolated && shape.cornerRadius==expected)
    }
    for (method in listOf("getBackgroundDrawable","getActiveBackgroundDrawable","getDisabledBackgroundDrawable")) {
        val shape=GradientDrawable()
        val p=Param(view,emptyArray(),shape)
        call(method,p)
        check(p.result===shape && shape.isolated && shape.cornerRadius==expected)
    }
}
fun main(args: Array<String>) {
    CCGridForHyperOSKt.initCCGridForHyperOS(null)
    check(PrefsBridge.reads==0)
    val path=arrayOf(File(args.single()).toURI().toURL())
    fun instance(loader: ClassLoader): Any {
        val type=loader.loadClass("miui.systemui.controlcenter.qs.tileview.QSTileItemIconView")
        check(type.classLoader === loader)
        CCGridForHyperOSKt.initCCGridForHyperOS(loader)
        return type.getDeclaredConstructor().newInstance()
    }
    URLClassLoader(path).use { a ->
        val first=instance(a)
        verify(first,72f)
        PrefsBridge.current=18
        URLClassLoader(path).use { b ->
            verify(instance(b),18f)
            verify(first,72f)
        }
    }
    check(PrefsBridge.reads==2)
    println("PASS default 72, second loader 18, first unchanged, seven callbacks per loader")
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
        plugin = root / "plugin"
        plugin.mkdir()
        tile = root / "QSTileItemIconView.java"
        tile.write_text("package miui.systemui.controlcenter.qs.tileview; "
                        "public class QSTileItemIconView { public float _cornerRadius; }", encoding="utf8")
        state = root / "QSTile.java"
        state.write_text("package com.android.systemui.plugins.qs; "
                         "public class QSTile { public static class State {} }", encoding="utf8")
        subprocess.run(["javac", "-d", plugin, tile, state], check=True)
        for name, body in FILES.items():
            (root/name).write_text(body, encoding="utf8")
        jar = root / "test.jar"
        if args.kotlin_lib:
            lib = args.kotlin_lib.resolve(strict=True)
            stdlib = next(lib.glob("kotlin-stdlib-[0-9]*.jar"))
            compiler = ["java", "-cp", str(lib / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                        "-no-reflect", "-no-stdlib", "-classpath", str(stdlib)]
            main_class = "com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.CaseKt"
            run = ["java", "-cp", str(jar) + os.pathsep + str(stdlib), main_class]
        else:
            compiler = [os.environ.get("KOTLINC", "kotlinc"), "-include-runtime"]
            run = ["java", "-jar", jar]
        subprocess.run([*compiler, "-nowarn", "-jvm-target", "17", source, *FILES, "-d", jar], cwd=root, check=True)
        subprocess.run([*run, plugin], cwd=root, check=True)


if __name__ == "__main__":
    main()
