# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the production video menu resolver on synthetic methods without Android.

JDK 17+ and kotlinc are required. Pass --kotlin-lib to use a Gradle lib directory,
and optionally --dexkit-jar to check API compatibility with a local DexKit JAR.
"""
import argparse, os, subprocess, tempfile
from pathlib import Path

STUBS={
'DeviceHelper.kt':"""package com.sevtinge.hyperceiler.libhook.utils.api
object DeviceHelper { object System {
    var os = 4f
    fun getHyperOSVersion() = os
} }
""",
'Android.kt':"""package android.content
class Context
""",
'Build.kt':"""package android.os
object Build { object VERSION { var SDK_INT = 37 } }
""",
'Log.kt':"""package com.sevtinge.hyperceiler.common.log
object XposedLog { fun d(tag:String, pkg:String, message:String) {} }
""",
'Preferences.kt':"""package com.sevtinge.hyperceiler.common.utils
object PrefsBridge {
    var mask = 0
    fun getBoolean(key:String) = (mask and when(key) {
        "security_center_unlock_s_resolution" -> 1
        "security_center_unlock_memc" -> 2
        "security_center_unlock_enhance_contours" -> 4
        else -> error("Unexpected key")
    }) != 0
}
""",
'Engine.kt':"""package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import java.lang.reflect.Method
class Call { var result:Boolean?=null }
class Hook {
    var enter:(Call)->Unit = {}
    var exit:(Call)->Unit = {}
    fun before(block:(Call)->Unit) { enter=block }
    fun after(block:(Call)->Unit) { exit=block }
    fun returnConstant(value:Boolean) = before { it.result=value }
}
val installed = mutableMapOf<Method,Hook>()
fun Method.createHook(block:Hook.()->Unit) {
    check(this !in installed)
    installed[this]=Hook().apply(block)
}
""",
'BaseHook.kt':"""package com.sevtinge.hyperceiler.libhook.base
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.*
abstract class BaseHook {
    val TAG = "test"
    val lpparam = Params()
    class Params { val packageName = "com.miui.securitycenter" }
    abstract fun useDexKit(): Boolean
    abstract fun initDexKit(): Boolean
    abstract fun init()
    fun <T> requiredMember(key:String, block:(DexKitBridge)->Any):T = error("stub")
    fun <T> requiredMemberList(key:String, block:(DexKitBridge)->MethodDataList):List<T> = error("stub")
    fun <T> optionalMemberList(key:String, block:(DexKitBridge)->MethodDataList):List<T> = error("stub")
}
"""}
FIXTURES={
'Enums.kt':"""package org.luckypray.dexkit.query.enums
enum class StringMatchType { Equals }
""",
'Result.kt':"""package org.luckypray.dexkit.result
import java.lang.reflect.Method
import org.luckypray.dexkit.*
data class MethodData(
    val method:Method, val usingStrings:Set<String> = setOf(), val invokes:List<MethodData> = listOf()
) {
    val descriptor:String = method.declaringClass.descriptorString()+"->"+method.name+
        method.parameterTypes.joinToString("", "(", ")") { it.descriptorString() }+method.returnType.descriptorString()
    val declaredClass = method.declaringClass
    val modifiers = method.modifiers
}
class MethodDataList(entries:List<MethodData> = listOf()):ArrayList<MethodData>(entries) {
    fun findMethod(block:Matcher.()->Unit):MethodDataList {
        val matcher=Matcher().apply(block)
        return MethodDataList(filter { matcher.matches(it) })
    }
}
""",
'Dex.kt':"""package org.luckypray.dexkit
import org.luckypray.dexkit.result.*
import org.luckypray.dexkit.query.enums.StringMatchType
class Matcher {
    var paramCount:Int?=null
    var declaredClass:String?=null
    var returnType:String?=null
    var type:String?=null
    var modifiers:Int=0
    val keys = mutableSetOf<String>()
    fun matcher(block:Matcher.()->Unit) = block()
    fun usingEqStrings(vararg values:String) { keys.addAll(values) }
    fun addUsingString(s:String,t:StringMatchType) { keys.add(s) }
    fun addUsingField(block:Matcher.()->Unit) = block()
    fun paramTypes(vararg values:String) { paramCount=values.size }
    fun matches(d:MethodData) = d.method.let { m ->
        d.usingStrings.containsAll(keys) && (m.modifiers and modifiers)==modifiers &&
            (paramCount==null || m.parameterCount==paramCount) &&
            (declaredClass==null || m.declaringClass.name==declaredClass) &&
            (returnType==null || m.returnType.name==returnType)
    }
}
object DexKitBridge {
    var rows=MethodDataList()
    fun findClass(block:Matcher.()->Unit):List<Class<*>> {
        val matcher=Matcher().apply(block)
        return rows.filter { matcher.matches(it) }.map { it.declaredClass }.distinct()
    }
    fun findMethod(block:Matcher.()->Unit) = rows.findMethod(block)
}
""",
'Test.kt':"""import android.content.Context
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.video.UnlockVideoSomeFunc as Rule
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*
import org.luckypray.dexkit.*
import org.luckypray.dexkit.result.*
import java.util.concurrent.FutureTask

enum class Tab { A, B }
object Builder {
    @JvmStatic fun title(ctx:Context, tab:Tab):List<Any> = emptyList()
    @JvmStatic fun wrong(ctx:Context, tab:String):List<Any> = emptyList()
}
object Owner {
    @JvmStatic fun sharp()=false
    @JvmStatic fun right()=false
    @JvmStatic fun left()=false
    @JvmStatic fun f()=false
    @JvmStatic fun g()=false
    @JvmStatic fun color(tag:String)=false
    @JvmStatic fun a(tag:String)=false
    @JvmStatic fun c(tag:String)=false
    @JvmStatic fun b(tag:String)=false
    @JvmStatic fun unknown(tag:String)=false
}
object Foreign { @JvmStatic fun a(tag:String)=false }
fun local(name:String, vararg invokes:MethodData, key:String?=null) =
    MethodData(Owner::class.java.declaredMethods.single { it.name==name },setOfNotNull(key),invokes.toList())
fun main(args:Array<String>) {
    val mask=args.single().toInt()
    PrefsBridge.mask=mask
    val sharp=local("sharp",key="debug.config.media.video.ais.support")
    val frc=local("left",key="ro.vendor.media.video.frc.support")
    val vpp=local("right",key="ro.vendor.media.video.vpp.support")
    val intended=listOf(local("c",sharp),local("a",local("f",frc)),local("b",local("g",vpp)))
    val noise=listOf(local("color"),intended[0].copy(method=Foreign::class.java.declaredMethods.single { it.name=="a" }))
    val selector=Builder::class.java.declaredMethods.single { it.name=="title" }
    val strings=setOf("VBFunctionManager","video_dolby","video_advanced_settings")
    fun build(flags:List<MethodData>)=MethodData(selector,strings,flags)
    fun configure(vararg builders:MethodData):Boolean {
        installed.clear()
        DexKitBridge.rows=MethodDataList(listOf(frc,sharp,vpp)+builders)
        return Rule.initDexKit()
    }
    check(!configure())
    repeat(12) { seed ->
        com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.os=listOf(4f,4.1f,4.5f)[seed%3]
        val inputs=(intended+noise+intended[1]).shuffled(kotlin.random.Random(seed))
        val main=build(inputs)
        check(!configure(main,main))
        check(!configure(main.copy(usingStrings=strings-"video_dolby")))
        check(!configure(main.copy(method=Builder::class.java.declaredMethods.single { it.name=="wrong" })))
        for (flag in intended) {
            check(!configure(build(inputs.filter { it!=flag })))
            check(!configure(build(inputs+flag.copy(method=local("unknown").method))))
        }
        check(!configure(build(listOf(intended[0],intended[1].copy(invokes=intended[1].invokes+intended[2].invokes)))))
        check(configure(main)==(mask!=0))
        Rule.init()
        fun displayed(native:Int):Int = (intended+noise).mapIndexed { i,d ->
            val result=Call().also { installed[d.method]?.enter?.invoke(it) }.result
            if(result ?: ((native and (1 shl i))!=0)) 1 shl i else 0
        }.sum()
        check(installed.size==if(mask==0) 0 else 1+Integer.bitCount(mask))
        val hook=installed[selector]
        check(displayed(0)==0)
        repeat(2) { hook?.enter?.invoke(Call()) }
        val differentThread=FutureTask { displayed(0) }
        Thread(differentThread).start()
        check(differentThread.get()==0)
        repeat(2) {
            for(native in 0..31) check(displayed(native)==(native or mask))
            hook?.exit?.invoke(Call())
        }
        check(displayed(0)==0)
    }
    installed.clear()
    DexKitBridge.rows=MethodDataList(listOf(sharp,frc,vpp)+intended+noise.take(1))
    android.os.Build.VERSION.SDK_INT=36
    check(Rule.initDexKit())
    android.os.Build.VERSION.SDK_INT=37
    com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.os=3f
    check(Rule.initDexKit())
    com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.os=5f
    check(Rule.initDexKit())
    println("PASS preference mask="+mask+" original menu, shuffled, ambiguous, missing, unrelated, thread, nested, cleanup")
}
"""}
FIXTURES['BaseHook.kt']=STUBS['BaseHook.kt'].replace('= error("stub")','= block(DexKitBridge).let { if (it is MethodData) it.method else it } as T',1).replace('= error("stub")','= block(DexKitBridge).map { it.method as T }')

def run():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source",nargs="?",type=Path)
    parser.add_argument("--kotlin-lib",type=Path)
    parser.add_argument("--dexkit-jar",type=Path)
    args=parser.parse_args()
    rule=args.source or Path(__file__).resolve().parents[2]/"library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/securitycenter/sidebar/video/UnlockVideoSomeFunc.kt"
    with tempfile.TemporaryDirectory() as folder:
        dst=Path(folder).resolve()
        if args.kotlin_lib:
            lib=args.kotlin_lib.resolve(strict=True)
            compiler=["java","-cp",str(lib/"*"),"org.jetbrains.kotlin.cli.jvm.K2JVMCompiler","-no-stdlib","-no-reflect"]
            libs=[str(next(lib.glob("kotlin-stdlib-[0-9]*.jar")))]
            output=dst/"classes"
        else:
            compiler=["kotlinc","-include-runtime"]
            output=dst/"tests.jar"
            libs=[]
        def compile_files(files, extra):
            fixtures=[]
            for key,source in files.items():
                file=dst/key
                file.write_text(source,encoding="utf-8")
                fixtures.append(file)
            cp=libs+extra
            subprocess.run([*compiler,"-nowarn","-jvm-target","17",*(["-cp",os.pathsep.join(cp)] if cp else []),"-d",output,rule.resolve(strict=True),*fixtures],cwd=dst,check=True)
        if args.dexkit_jar:
            compile_files(STUBS,[str(args.dexkit_jar.resolve(strict=True))])
            print("PASS production file compiled with real DexKit API")
        compile_files({**STUBS,**FIXTURES},[])
        for mask in range(8):
            subprocess.run(["java","-cp",os.pathsep.join([str(output),*libs]),"TestKt",str(mask)],cwd=dst,check=True)
if __name__=="__main__":
    run()
