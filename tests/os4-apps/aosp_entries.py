#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""JVM tests for the two production app-manager header hooks.

Run python3 tests/os4-apps/aosp_entries.py [--hooks path/to/securitycenter/app].
No Android dependency, APK, network or device. Requires JDK 17 and kotlinc.
A bundled Gradle Kotlin compiler can be selected with --kotlin-lib <gradle>/lib.
"""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

PACKAGE = "com.sevtinge.hyperceiler.libhook"
FIXTURES = {
"SuppressLint": """
package android.annotation
annotation class SuppressLint(vararg val value: String)
""",
"Bundle": """
package android.os
class UserHandle
class Bundle {
    val entries = mutableMapOf<String,Any>()
    fun putString(key:String,value:String) { entries[key]=value }
    fun putInt(key:String,value:Int) { entries[key]=value }
}
""",
"Intent": """
package android.content
class Intent(val action:String=ACTION_MAIN) {
    companion object { const val ACTION_MAIN="android.intent.action.MAIN" }
    val extras=mutableMapOf<String,Any>()
    var pkg=""
    var target=""
    fun getStringExtra(key:String) = extras[key] as? String
    fun getIntExtra(key:String,fallback:Int) = extras[key] as? Int ?: fallback
    fun setClassName(name:String,cls:String)=apply { pkg=name; target=cls }
    fun putExtra(name:String,value:Any)=apply { extras[name]=value }
}
""",
"Activity": """
package android.app
import android.content.Intent
import com.sevtinge.hyperceiler.libhook.R
class Activity(val intent:Intent?) {
    val resources=Resources()
    fun getString(id:Int)=resources.getString(id)
}
class Resources {
    fun getIdentifier(name:String,type:String,pkg:String):Int {
        check(pkg=="com.miui.securitycenter")
        return when(type+"/"+name) {
            "id/miuix_action_end_menu_group" -> 31
            "drawable/icon_settings" -> 32
            "string/app_manager_app_info_label" -> if (missingTitle) 0 else 33
            else -> error("Unexpected resource")
        }
    }
    fun getString(id:Int):String=when(id) {
        33 -> "App info"
        R.string.security_center_aosp_app_info_label -> "AOSP app info"
        R.string.security_center_aosp_app_manager_label -> "AOSP app manager"
        R.string.security_center_aosp_app_manager -> "Add AOSP app manager entry"
        else -> error("Unknown string")
    }
    companion object { var missingTitle=false }
}
""",
"Menu": """
package android.view
import android.content.Intent
class Menu {
    val items=mutableListOf<MenuItem>()
    fun add(group:Int,id:Int,order:Int,title:String):MenuItem {
        check(group==31)
        return MenuItem(title).also { items.add(it) }
    }
}
class MenuItem(val title:String) {
    companion object { const val SHOW_AS_ACTION_ALWAYS=2 }
    lateinit var intent:Intent
    var iconId=0
    var actionMode=0
    fun setIcon(id:Int) { iconId=id }
    fun setShowAsAction(mode:Int) { actionMode=mode }
}
""",
"R": """
package com.sevtinge.hyperceiler.libhook
object R {
    object string {
        const val security_center_aosp_app_info_label=1
        const val security_center_aosp_app_manager_label=2
        const val security_center_aosp_app_manager=3
    }
}
""",
"AppsTool": """
package com.sevtinge.hyperceiler.libhook.utils.hookapi.tool
object AppsTool { fun getModuleRes(activity:android.app.Activity)=activity.resources }
""",
"BaseHook": """
package com.sevtinge.hyperceiler.libhook.base
abstract class BaseHook { abstract fun init() }
""",
"Methods": """
package io.github.lingqiqi5211.ezhooktool.core.java
object Methods {
    fun callStaticMethod(cls:Class<*>,method:String):Any {
        check(cls==android.os.UserHandle::class.java && method=="myUserId")
        return 0
    }
}
""",
"Query": """
package io.github.lingqiqi5211.ezhooktool.core
fun loadClass(name:String)=name
class Query {
    fun name(s:String) { check(s=="onCreateOptionsMenu") }
}
fun String.findMethod(block:Query.()->Unit):String { Query().block(); return this }
""",
"Ez": """
package io.github.lingqiqi5211.ezhooktool.xposed
import android.app.Activity
object EzXposed {
    lateinit var appContext:Activity
    const val packageName="com.miui.securitycenter"
    fun initAppContext(activity:Activity,flag:Boolean) { appContext=activity }
}
""",
"Hook": """
package io.github.lingqiqi5211.ezhooktool.xposed.dsl
class Param(val thisObject:Any,val args:Array<Any>)
val callbacks=mutableMapOf<String,(Param)->Unit>()
class Hook(val type:String) {
    fun after(block:(Param)->Unit) { check(callbacks.put(type,block)==null) }
}
fun String.createHook(block:Hook.()->Unit) { Hook(this).block() }
""",
"Test": """
import android.app.Activity
import android.app.Resources
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.app.*
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*
fun run(name:String, source:Intent?):Menu {
    val menu=Menu()
    callbacks.getValue("com.miui.appmanager."+name)(Param(Activity(source),arrayOf(menu)))
    for(item in menu.items) {
        check(item.iconId==32 && item.actionMode==2)
        check(item.intent.action==Intent.ACTION_MAIN && item.intent.pkg=="com.android.settings")
    }
    return menu
}
fun main(args:Array<String>) {
    val mode=args.single()
    if(mode=="manager") {
        AddAppManagerEntry.init()
        val item=run("AppManagerMainActivity",Intent()).items.single()
        check(item.title=="AOSP app manager") { "Toolbar must use a destination label" }
        check(item.intent.target=="com.android.settings.applications.ManageApplications")
    } else {
        Resources.missingTitle = mode=="missing"
        AddAppInfoEntry.init()
        val fixture="test.fixture"
        val name="ApplicationsDetailsActivity"
        val source=Intent().putExtra("package_name",fixture)
        val items=run(name,source).items
        if(mode=="missing") {
            val item = items.single()
            check(item.intent.extras[":settings:show_fragment_title"] == "AOSP app info")
            check((item.intent.extras[":settings:show_fragment_args"] as Bundle).entries["package"] == fixture)
        } else {
            val item=items.single()
            check(item.title=="AOSP app info")
            check(item.intent.target=="com.android.settings.SubSettings")
            val extras=item.intent.extras
            check(extras[":settings:show_fragment_title"]=="App info")
            check(extras[":settings:show_fragment"]=="com.android.settings.applications.appinfo.AppInfoDashboardFragment")
            val bundle=extras[":settings:show_fragment_args"] as Bundle
            check(bundle.entries["package"]==fixture)
            check(run(name,null).items.isEmpty())
            check(run(name,Intent()).items.isEmpty())
            check(run(name,Intent().putExtra("package_name","  ")).items.isEmpty())
        }
    }
    println("AOSP toolbar check passed: "+mode)
}
"""}

def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--hooks", type=Path)
    ap.add_argument("--kotlin-lib", type=Path)
    ap.add_argument("--only", choices=("info", "manager", "missing"))
    args = ap.parse_args()
    hooks = args.hooks or (Path(__file__).resolve().parents[2]/"library/libhook/src/main/java" /
                            PACKAGE.replace(".", "/") / "rules/securitycenter/app")
    with tempfile.TemporaryDirectory() as folder:
        cwd = Path(folder)
        sources = [(hooks / (name+".kt")).resolve(strict=True)
                   for name in ("AddAppManagerEntry", "AddAppInfoEntry")]
        for name, data in FIXTURES.items():
            fixture = cwd / (name+".kt")
            fixture.write_text(data, encoding="utf-8")
            sources.append(fixture)
        if args.kotlin_lib:
            lib = args.kotlin_lib.resolve(strict=True)
            compiler = ["java", "-cp", str(lib/"*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                        "-no-stdlib", "-no-reflect", "-classpath", str(next(lib.glob("kotlin-stdlib-[0-9]*.jar")))]
            out = cwd / "classes"
            run = ["java", "-cp", str(out)+os.pathsep+str(lib/"*"), "TestKt"]
        else:
            compiler = [shutil.which("kotlinc") or "kotlinc", "-include-runtime"]
            out = cwd/"cases.jar"
            run = ["java", "-jar", out]
        subprocess.run([*compiler, "-jvm-target","17", "-d",out,*sources], cwd=cwd, check=True)
        ok = True
        for mode in ([args.only] if args.only else ("manager","info","missing")):
            ok &= subprocess.run([*run, mode], cwd=cwd).returncode == 0
        if not ok:
            raise SystemExit(1)

if __name__ == "__main__":
    main()
