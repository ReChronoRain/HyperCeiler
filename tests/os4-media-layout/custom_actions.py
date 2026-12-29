# SPDX-License-Identifier: AGPL-3.0-or-later
"""Compile NewUnlockCustomActions.kt in isolation with JDK 17+ and KOTLIN_HOME."""
from pathlib import Path
import sys, os, re, tempfile, subprocess
HERE=Path(__file__).resolve().parent
FIXTURES=r'''
package com.sevtinge.hyperceiler.libhook.base
object Host {
    val types=mutableMapOf<String,Class<*>>()
    var callback:(()->Unit)?=null
    var scans=0
    var reads=0
}
abstract class BaseHook {
    abstract fun init()
    fun findClassIfExists(name:String):Class<*>? {
        Host.scans++
        return Host.types[name]
    }
    fun findFieldIfExists(type:Class<*>, name:String):java.lang.reflect.Field? {
        Host.reads++
        return try { type.getDeclaredField(name) } catch(e:NoSuchFieldException) { null }
    }
}
package com.sevtinge.hyperceiler.libhook.utils.api
object DeviceHelper {
    object System {
        var sdk=37
        fun isMoreAndroidVersion(value:Int)=sdk>=value
    }
}
package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import com.sevtinge.hyperceiler.libhook.base.Host
fun Class<*>.beforeHookMethod(name:String,type:Class<*>,block:()->Unit) {
    check(this==Runnable::class.java && name=="invoke" && type==Any::class.java)
    check(Host.callback==null)
    Host.callback=block
}
// Old implementation only, used for a red/green comparison on the same input.
fun Class<*>.getStaticObjectField(name:String):Any?=getField(name).get(null)
fun Any.setObjectField(name:String,v:Any) = javaClass.getDeclaredField(name).run {
    isAccessible=true
    set(this@setObjectField,v)
}
package trial
import com.sevtinge.hyperceiler.libhook.base.Host
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3.NewUnlockCustomActions as Rule
private const val NEW="com.android.systemui.media.controls.domain.pipeline.MediaActionsKt\$\$ExternalSyntheticLambda0"
private const val OLD="com.android.systemui.media.controls.domain.pipeline.LegacyMediaDataManagerImpl\$createActionsFromState\$customActions\$1"
private const val MIUI="com.miui.systemui.notification.NotificationSettingsManager"
private const val AOSP="com.android.systemui.statusbar.notification.NotificationSettingsManager"
class Settings(src:List<String>?) {
    companion object { @JvmField var sINSTANCE:Settings?=null }
    @JvmField var mHiddenCustomActionsList:List<String>?=src
    @JvmField val mHiddenCustomActionsListLocal:List<String>?=src
    @JvmField val untouched=src
}
class OnlyMain {
    companion object { @JvmField var sINSTANCE=OnlyMain() }
    @JvmField var mHiddenCustomActionsList=arrayListOf("test")
}
class OnlyLocal {
    companion object { @JvmField var sINSTANCE=OnlyLocal() }
    @JvmField var mHiddenCustomActionsList=42
    @JvmField val mHiddenCustomActionsListLocal:List<String> = listOf("test")
}
class StaticList {
    companion object {
        @JvmField var sINSTANCE=StaticList()
        @JvmField var mHiddenCustomActionsList=listOf("ignore")
    }
}
class InstanceOnly {
    @JvmField var sINSTANCE:Any?=null
    @JvmField var mHiddenCustomActionsList=listOf("ignore")
}
private fun install(sdk:Int,manager:Class<*>?,pkg:String=MIUI,callback:Boolean=true) {
    Host.types.clear()
    Host.callback=null;Host.scans=0;Host.reads=0
    if (callback) Host.types[if (sdk>=36) NEW else OLD]=Runnable::class.java
    if (manager!=null) Host.types[pkg]=manager
    System.sdk=sdk
    Rule.init()
}
private fun modern(sdk:Int) {
    Settings.sINSTANCE=null
    install(sdk,Settings::class.java)
    val run=Host.callback!!
    run() // SystemUI not ready
    val initial=listOf("entry")
    val m=Settings(initial)
    Settings.sINSTANCE=m
    run()
    val cloud=m.mHiddenCustomActionsList!!
    val local=m.mHiddenCustomActionsListLocal!!
    check(cloud.isEmpty() && local.isEmpty() && cloud!==local)
    check(m.untouched===initial && initial==listOf("entry"))
    val names=Host.scans
    val fields=Host.reads
    var replaced=0
    var prev1=cloud
    var prev2=local
    repeat(10000) {
        run()
        if (m.mHiddenCustomActionsList!==prev1) replaced++
        if (m.mHiddenCustomActionsListLocal!==prev2) replaced++
        prev1=m.mHiddenCustomActionsList!!
        prev2=m.mHiddenCustomActionsListLocal!!
    }
    println("SDK $sdk replacements after warmup = $replaced / 20000")
    check(replaced==0) {"Repeated empty-list allocation"}
    check(Host.scans==names && Host.reads==fields)
    m.mHiddenCustomActionsList=initial // onCloudDataUpdated
    run()
    check(m.mHiddenCustomActionsList!!.isEmpty() && m.mHiddenCustomActionsListLocal===local)
    m.mHiddenCustomActionsList=local // onLocalDataUsed
    run()
    check(m.mHiddenCustomActionsList===local)
    val fresh=Settings(null)
    Settings.sINSTANCE=fresh
    run()
    check(fresh.mHiddenCustomActionsList!!.isEmpty() && fresh.mHiddenCustomActionsListLocal!!.isEmpty())
    val alias=arrayListOf("other")
    val next=Settings(alias)
    Settings.sINSTANCE=next
    run()
    check(alias==listOf("other") && next.mHiddenCustomActionsList!!.isEmpty())
    check(next.mHiddenCustomActionsListLocal!!.isEmpty())
}
fun main() {
    modern(37);modern(36)
    for (pkg in listOf(MIUI,AOSP)) {
        val src=listOf("legacy")
        val old=Settings(src)
        Settings.sINSTANCE=old
        install(35,Settings::class.java,pkg)
        val names=Host.scans
        val fields=Host.reads
        val run=Host.callback!!
        run()
        val first=old.mHiddenCustomActionsList!!
        repeat(1000){run()}
        check(first.isEmpty() && old.mHiddenCustomActionsList===first && old.mHiddenCustomActionsListLocal===src)
        check(Host.scans==names && Host.reads==fields)
    }
    install(36,OnlyMain::class.java)
    Host.callback!!()
    check(OnlyMain.sINSTANCE.mHiddenCustomActionsList.isEmpty())
    install(37,OnlyLocal::class.java)
    Host.callback!!()
    check(OnlyLocal.sINSTANCE.mHiddenCustomActionsList==42 && OnlyLocal.sINSTANCE.mHiddenCustomActionsListLocal.isEmpty())
    for (type in listOf(null,Any::class.java,StaticList::class.java,InstanceOnly::class.java)) {
        install(37,type)
        check(Host.callback==null)
    }
    install(37,Settings::class.java,AOSP)
    check(Host.callback==null)
    install(37,Settings::class.java,callback=false)
    check(Host.callback==null)
    println("PASS modern, legacy dual package, reload, null, alias, final local, missing/wrong fields and callbacks")
}
'''
def main():
    src=(Path(sys.argv[1]) if len(sys.argv)>1 else HERE.parents[1]/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui/controlcenter/media3/NewUnlockCustomActions.kt').resolve()
    kotlin=Path(os.environ['KOTLIN_HOME'])
    with tempfile.TemporaryDirectory() as tmp:
        tmp=Path(tmp)
        for i,part in enumerate(re.split(r'(?m)(?=^package )',FIXTURES)):
            if part.strip():(tmp/f'Mock{i}.kt').write_text(part,encoding='utf8')
        jar=tmp/'tests.jar'
        subprocess.run(['java','-cp',kotlin/'lib/kotlin-compiler.jar','org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                        '-kotlin-home',kotlin,'-d',jar,src,*tmp.glob('*.kt')],cwd=tmp,check=True)
        run=subprocess.run(['java','-cp',os.pathsep.join([str(jar),str(kotlin/'lib/kotlin-stdlib.jar')]),'trial.Mock4Kt'],
                           cwd=tmp,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True)
        print(run.stdout,end='')
        if '--expect-old' in sys.argv:
            if not run.returncode or 'Repeated empty-list allocation' not in run.stdout or '20000 / 20000' not in run.stdout:
                raise SystemExit('Did not reproduce original problem')
        else:run.check_returncode()
if __name__=='__main__':main()
