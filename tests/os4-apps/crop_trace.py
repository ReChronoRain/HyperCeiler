# SPDX-License-Identifier: AGPL-3.0-or-later
"""Verify that crop instrumentation preserves the result independently of logging and build type."""
from pathlib import Path
import os
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
src = root / "library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/mediaeditor/UnlockMinimumCropLimit2.kt"
with tempfile.TemporaryDirectory() as temp:
    d = Path(temp)
    cases = {
 'Log':'''package android.util
object Log {
 var count=0
 var fail=false
 fun i(tag:String,text:String):Int{
    check(tag=="HCTargetPath"&&text=="CROP LIMIT_USED")
    count++
    if(fail)error("log disabled")
    return 0
 }
}''',
 'BuildConfig':'''package com.sevtinge.hyperceiler.libhook
object BuildConfig {var DEBUG=true}
''',
 'BaseHook':'''package com.sevtinge.hyperceiler.libhook.base
import java.lang.reflect.Method
class Query {
 var returnType="";var paramCount=0;var modifiers=0
 fun usingNumbers(a:Float){check(a==0.5f)}
 fun addInvoke(s:String){check(s=="Ljava/lang/Math;->max(II)I")}
 fun matcher(run: Query.()->Unit)=run()
}
class Bridge {fun findMethod(run:Query.()->Unit):List<Method>{Query().run();return BaseHook.methods}}
abstract class BaseHook{
 companion object {var methods=emptyList<Method>()}
 abstract fun initDexKit():Boolean
 abstract fun useDexKit():Boolean
 abstract fun init()
 fun requiredMemberList(key:String, test:(Bridge)->List<Method>):List<Method>{check(key=="MinimumCropLimit2");return test(Bridge())}
}''',
 'Dsl':'''package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import java.lang.reflect.Method
val calls=mutableListOf<()->Int>()
class Dsl {
 fun replace(f:(Any)->Int){calls.add{f(Unit)}}
 fun returnConstant(i:Int){calls.add{i}}
}
fun Method.createHook(f:Dsl.()->Unit){Dsl().f()}''',
 'Crop':'''package com.miui.mediaeditor.photo.crop.obsoletes
class Crop {class p {fun a()=200}}
class Other {fun a()=200}''',
 'Run':'''import com.miui.mediaeditor.photo.crop.obsoletes.*
import com.sevtinge.hyperceiler.libhook.BuildConfig
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.mediaeditor.UnlockMinimumCropLimit2 as hook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.calls
import android.util.Log
fun main(){
 val a=Crop.p::class.java.getMethod("a");val b=Other::class.java.getMethod("a")
 for(debug in listOf(true,false))for(targets in listOf(listOf(a),listOf(b),listOf(a,b)))for(fail in listOf(false,true)){
  calls.clear();BuildConfig.DEBUG=debug;BaseHook.methods=targets;Log.count=0;Log.fail=fail
  check(hook.useDexKit()&&hook.initDexKit());hook.init()
  check(calls.size==targets.size&&Log.count==0)
  calls.forEach{f->repeat(80){check(f()==0)}}
  check(Log.count==if(debug&&targets==listOf(a))1 else 0)
 }
 println("PASS 12 combinations incl release, other targets, ambiguous targets, failing logger and repeated calls")
}'''
    }
    for name, value in cases.items():
        (d / (name + '.kt')).write_text(value, encoding='utf-8')
    kt = Path(os.environ['KOTLIN_HOME'])
    subprocess.run([kt/'bin/kotlinc',src,*d.glob('*.kt'),'-d',d/'out.jar'],check=True)
    subprocess.run(['java','-cp',os.pathsep.join([str(d/'out.jar'), str(kt/'lib/kotlin-stdlib.jar')]),'RunKt'],check=True)
