#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run production bubble list code against local synthetic fixtures only.

Requires a JDK supporting --release 17 and either kotlinc or --kotlin-lib DIR.
The stubs only capture local function objects. No Android APIs, packages, private APIs
or remote services are used. A second compilation counts public reflection lookups
at their source sites and must preserve the exact result and construction trace.
"""
from pathlib import Path
from tempfile import TemporaryDirectory
import argparse, hashlib, os, re, subprocess

MODULE = 'com.sevtinge.hyperceiler.libhook.rules.securitycenter'
REL = 'library/libhook/src/main/java/' + MODULE.replace('.', '/')
MAIN = 'RemoveConversationBubbleSettingsRestriction.kt'

KOTLIN = {
    'Base.kt': '''package com.sevtinge.hyperceiler.libhook.base
abstract class BaseHook {
    abstract fun init()
    fun debugCallbackError(step:String,error:Throwable) {fixture.Simulation.errors.add(error.javaClass.simpleName)}
}
''',
    'Annotation.kt': '''package android.annotation
annotation class SuppressLint(vararg val value:String)
''',
    'Context.kt': '''package android.content
class Context
''',
    'ArrayMap.kt': '''package android.util
class ArrayMap<K,V>:LinkedHashMap<K,V> {
    constructor():super()
    constructor(m:Map<out K,V>):super(m)
}
class MiuiMultiWindowUtils
''',
    'Stub.kt': '''package org.lsposed.hiddenapibypass
import fixture.Simulation
object HiddenApiBypass {
    fun invoke(owner:Class<*>, target:Any?, name:String, context:Any):Any? {
        check(owner==android.util.MiuiMultiWindowUtils::class.java && target==null)
        check(name=="getFreeformSuggestionList" && context===Simulation.context)
        Simulation.sourceCalls++
        if(Simulation.badSource)error("suggestions unavailable")
        if(Simulation.fault=="badList")return 7
        if(Simulation.fault=="nullList")return null
        return Simulation.input
    }
}
''',
    'Lookup.kt': '''package io.github.lingqiqi5211.ezhooktool.core
import fixture.Simulation
fun loadClass(name:String):Class<*> = when(name) {
    "com.miui.bubbles.settings.BubblesSettings" -> Simulation::class.java
    "com.miui.bubbles.settings.BubbleApp" -> when {
        Simulation.missingClass -> error("no row class")
        Simulation.fault=="linkage" -> throw NoClassDefFoundError("synthetic row unavailable")
        else -> Simulation.rowType
    }
    else -> error("outside fixture")
}
class Selector { fun name(s:String){check(s=="getDefaultBubbles")} }
fun Class<*>.findMethod(spec:Selector.()->Unit):Selector {
    check(this==Simulation::class.java)
    return Selector().apply(spec)
}
''',
    'Callback.kt': '''package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import fixture.Simulation
import io.github.lingqiqi5211.ezhooktool.core.Selector
class Local(val thisObject:Any,original:Any?=null,val hasThrowable:Boolean=false,val isSkipped:Boolean=false) {
    var writes=0
    var result:Any?=original
        set(value){writes++;field=value}
}
class Collector {
    fun before(block:(Local)->Unit) { Simulation.after=false;Simulation.action=block }
    fun after(block:(Local)->Unit) { Simulation.after=true;Simulation.action=block }
}
fun Selector.createHook(block:Collector.()->Unit) { Collector().block() }
fun Any?.getObjectField(name:String):Any? {
    check(this===Simulation)
    return when(name) {
        "mContext" -> if(Simulation.fault=="noContext")null else Simulation.context
        "mCurrentUserId" -> if(Simulation.fault=="badUser")"invalid" else Simulation.user
        else -> error("outside fixture")
    }
}
''',
    'Replay.kt': '''package fixture
import android.util.ArrayMap
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.Local
import java.lang.reflect.InvocationTargetException
import java.util.IdentityHashMap
import java.util.Base64

object Simulation {
    val context=android.content.Context()
    lateinit var action:(Local)->Unit
    var input:List<*> = emptyList<String>()
    var user=0
    var after=false
    val errors=mutableListOf<String>()
    var fault=""
    var rowType:Class<*> = Rows.Normal::class.java
    var sourceCalls=0
    var badSource=false
    var missingClass=false
}
private data class Native(val key:String,val checked:Boolean)
private val trace=StringBuilder()
private var cases=0
private val modern=NEW_VERSION
private var counted=false
private fun sample(label:String,names:List<*>,user:Int,type:Class<*>,fail:String="",at:Int=0) {
    cases++
    Simulation.rowType=type
    Simulation.user=user
    Simulation.input=names
    Simulation.sourceCalls=0
    Simulation.badSource=fail=="source"
    Simulation.missingClass=fail=="class"
    Rows.reset(fail,at)
    val original=ArrayMap<String,Any>()
    original["fixture.oem"]=Native("fixture.oem",false)
    original["fixture.2"]=Native("fixture.2",true)
    val preserved=original.toMap()
    Simulation.errors.clear()
    val param=Local(Simulation,if(modern)original else null)
    val ex=runCatching { Simulation.action(param) }.exceptionOrNull()
    check(original.size==2 && original.keys==preserved.keys && preserved.all{(k,v)->original[k]===v}){
        "$label: failed to preserve native map"
    }
    if(fail!="class")check(Simulation.sourceCalls==1)
    val valid=names.filterIsInstance<String>().filter{it.isNotBlank()}
    val create=if(modern)valid.distinct().filterNot(original::containsKey) else valid
    if(fail.isEmpty()){
        check(ex==null) {"$label unexpected exception $ex"}
        check(Simulation.errors.isEmpty())
        val result=param.result as ArrayMap<*,*>
        val expected=if(modern) original.keys+valid else valid.toSet()
        check(result.keys==expected)
        if(modern) {
            check(preserved.all{(k,v)->result[k]===v})
            if(create.isNotEmpty())check(result!==original)
            if(create.isEmpty())check(result===original)
            check(param.writes==(if(create.isEmpty())0 else 1))
        }
        check(Rows.created==create.size && Rows.marked==create.size)
        val distinct=IdentityHashMap<Any,Boolean>()
        for((i,name) in create.withIndex()){
            val row=Rows.all[i]
            check(row.name==name && row.user==user && row.touched && row.isChecked==!modern && row.javaClass==type)
            check(distinct.put(row,true)==null)
        }
        for(name in create.distinct()){
            check(result[name]===Rows.all[create.lastIndexOf(name)])
        }
        trace.append(expected.sorted().joinToString("|"){key ->
            val row=result[key]
            if(row is Rows.Normal) "$key,$user,$label,"+row.serial+","+row.isChecked else "$key,native,"+row
        })
        if(counted){
            if(!modern)check(Rows.ctors==create.size&&Rows.methods==create.size)
            else if(create.isNotEmpty())check(Rows.ctors==1&&Rows.methods==1)
            else check(Rows.ctors==0&&Rows.methods==0)
        }
    }else{
        if(modern){
            check(ex==null) {"$label did not contain $ex"}
            check(param.writes==0 && Simulation.errors.size==1)
            check(param.result===original) {"$label replaced native result after failure"}
        } else check(param.result==null)
        when(fail){
            "new","set" -> {
                if(!modern)check(ex is InvocationTargetException && ex.cause is IllegalArgumentException)
                check(Rows.created==at && Rows.marked==at-(if(fail=="new")1 else 0))
            }
            "missingNew" -> {
                if(!modern)check(ex is NoSuchMethodException)
                check(Rows.created==0 && Rows.marked==0)
            }
            "missingSet" -> {
                if(!modern)check(ex is NoSuchMethodException)
                check(Rows.created==(if(modern)0 else 1) && Rows.marked==0)
            }
            "source","class" -> {
                if(!modern)check(ex is IllegalStateException)
                check(Rows.created==0&&Rows.marked==0)
            }
            else -> error("bad fixture")
        }
        trace.append("$fail,$at,$user,"+ex?.javaClass?.name)
    }
    trace.append('/').append(Rows.events).append(';')
    println("case=$label n="+names.size+" new="+Rows.created+" calls="+Rows.marked+
        " constructors="+Rows.ctors+" methods="+Rows.methods+" sameMap="+(param.result===original))
}
private fun invalidHost(){
    Simulation.badSource=false;Simulation.missingClass=false;Simulation.sourceCalls=0
    Simulation.rowType=Rows.Normal::class.java
    Simulation.input=listOf("fixture.new")
    Rows.reset("",0)
    for(original in listOf(null,Any(),mapOf("fixture.x" to Any()))){
        val p=Local(Simulation,original)
        Simulation.action(p)
        check(p.result===original&&p.writes==0)
        check(Rows.created==0&&Rows.marked==0)
        cases++
    }
    check(Simulation.sourceCalls==0)
    for(fault in listOf("throwable","skipped","noContext","badUser","badList","nullList","linkage")){
        Simulation.fault=fault
        Simulation.errors.clear()
        Simulation.sourceCalls=0
        val map=ArrayMap<String,Any>().apply {put("fixture.oem",Native("oem",true))}
        val p=Local(Simulation,map,fault=="throwable",fault=="skipped")
        Simulation.action(p)
        check(p.result===map&&p.writes==0&&map.size==1)
        check(Rows.created==0&&Rows.marked==0&&Rows.ctors==0&&Rows.methods==0)
        check(Simulation.sourceCalls==if(fault in listOf("badList","nullList","linkage"))1 else 0)
        if(fault=="linkage")check(Simulation.errors==listOf("NoClassDefFoundError"))
        else check(Simulation.errors.isEmpty())
        cases++
    }
    Simulation.fault=""
}
fun main(args:Array<String>){
    counted=args.single()=="count"
    val name=if(counted)"fixture.counted" else "com.sevtinge.hyperceiler.libhook.rules.securitycenter"
    val rule=Class.forName("$name.RemoveConversationBubbleSettingsRestriction").getConstructor().newInstance()
    rule.javaClass.getMethod("init").invoke(rule)
    check(Simulation.after==modern)
    val a=Rows.Normal::class.java
    val b=Rows.Alternate::class.java
    val dup=listOf("fixture.alpha","fixture.beta","fixture.alpha")
    val unique=listOf("fixture.alpha","fixture.beta","fixture.gamma")
    sample("empty",emptyList<String>(),0,a)
    sample("one",listOf("fixture.solo"),0,a)
    sample("dup",dup,10,a)
    sample("inherited",dup,999,b)
    sample("other_user",dup,0,a)
    for(i in listOf(1,2,3)){
        sample("new$i",unique,10,a,"new",i)
        sample("set$i",unique,10,a,"set",i)
    }
    for(c in listOf(Rows.NoCtor::class.java,Rows.NoSetter::class.java)){
        sample("empty"+c.simpleName,emptyList<String>(),10,c)
        sample(c.simpleName,unique,10,c,if(c==Rows.NoCtor::class.java)"missingNew" else "missingSet")
    }
    sample("source",unique,0,a,"source")
    sample("class",unique,0,a,"class")
    sample("unique",List(768){"fixture.unique"+it},10,b)
    sample("repeat",List(768){"fixture."+(it%509)},0,a)
    sample("again",dup,10,b)
    if(modern) {
        sample("retained",listOf("fixture.oem","fixture.2","fixture.oem"),999,a)
        sample("invalid",listOf(null,false,2,"","  ","fixture.oem","fixture.valid",7,"fixture.valid"),10,a)
        sample("noadd",listOf(null,7,false,"","   "),0,b)
        invalidHost()
    }
    println("total="+cases+" trace="+Base64.getEncoder().encodeToString(trace.toString().toByteArray()))
}
''',
}
ROWS = '''package fixture;
import java.util.*;
public final class Rows {
    static String fail;
    static int at;
    public static int created,marked,ctors,methods;
    public static final List<Normal> all=new ArrayList<>();
    public static final StringBuilder events=new StringBuilder();
    public static void reset(String fault,int atRow) {
        fail=fault;at=atRow;created=marked=ctors=methods=0;all.clear();events.setLength(0);
    }
    public static <T> Class<T> constructor(Class<T> cls){ctors++;return cls;}
    public static <T> Class<T> method(Class<T> cls){methods++;return cls;}
    public static class Normal {
        public final String name;
        public final int user,serial;
        public boolean isChecked=true,touched;
        public Normal(String name,int user){
            this.name=name;this.user=user;this.serial=++created;
            events.append("new,").append(name).append(',').append(user).append(';');
            if(fail.equals("new")&&at==serial)throw new IllegalArgumentException("ctor");
            all.add(this);
        }
        public Normal(String name,Integer user){throw new AssertionError("boxed ctor");}
        public void setChecked(boolean value){
            if(touched)throw new AssertionError("twice");
            touched=true;
            marked++;
            events.append("set,").append(serial).append(',').append(value).append(';');
            if(fail.equals("set")&&at==serial)throw new IllegalArgumentException("setter");
            isChecked=value;
        }
        public void setChecked(Boolean value){throw new AssertionError("boxed setter");}
    }
    public static final class Alternate extends Normal{
        public Alternate(String name,int user){super(name,user);}
    }
    public static final class NoCtor { public NoCtor(String name,Integer user){} }
    public static final class NoSetter {
        public NoSetter(String name,int user){created++;}
        public void setChecked(Boolean b){throw new AssertionError("boxed setter");}
    }
}
'''

def measured(src):
    # Keep the original Kotlin call and Class object. Only count evaluations of its receiver.
    result=src.replace('package '+MODULE,'package fixture.counted')
    assert result!=src
    for name,fn in [('getConstructor','constructor'),('getMethod','method')]:
        regex=r'(?<![\w.])([A-Za-z_]\w*)\s*\.\s*'+name+r'\s*\('
        result,n=re.subn(regex,r'fixture.Rows.'+fn+r'(\1).'+name+'(',result)
        if n!=1:raise ValueError(f'Check the public {name} lookup site ({n} occurrences)')
    return result

def replay(src,kotlin_lib):
    src=src.resolve()
    if src.is_dir():src=src/MAIN
    data=src.read_text(encoding='utf8')
    modern='fun mergeBubbleApps' in data
    print(('after' if modern else 'before'),hashlib.sha256(src.read_bytes()).hexdigest(),flush=True)
    with TemporaryDirectory() as temp:
        d=Path(temp)
        def run(args):
            return subprocess.run([str(x) for x in args],cwd=d,check=True,timeout=90,
                                  encoding='utf8',stdout=subprocess.PIPE).stdout
        classes=d/'classes'
        classes.mkdir()
        (d/'Rows.java').write_text(ROWS,encoding='utf8')
        run(['javac','--release','17','-encoding','UTF-8','-proc:none','-d',classes,'Rows.java'])
        for path,text in KOTLIN.items():
            (d/path).write_text(text.replace('NEW_VERSION',str(modern).lower()),encoding='utf8')
        (d/'Counted.kt').write_text(measured(data),encoding='utf8')
        if kotlin_lib:
            lib=kotlin_lib.resolve()
            jars=sorted(lib.glob('kotlin-stdlib-[0-9]*.jar'))
            if not jars:jars=[lib/'kotlin-stdlib.jar']
            compiler=['java','-cp',str(lib/'*'),'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                      '-no-stdlib','-no-reflect','-classpath',os.pathsep.join(map(str,[classes,jars[-1]]))]
            output=d/'target'
            launch=['java','-ea','-cp',os.pathsep.join(map(str,[output,classes,jars[-1]])),'fixture.ReplayKt']
        else:
            compiler=[os.environ.get('KOTLINC','kotlinc'),'-include-runtime','-classpath',classes]
            output=d/'target.jar'
            launch=['java','-ea','-cp',os.pathsep.join(map(str,[output,classes])),'fixture.ReplayKt']
        run([*compiler,'-nowarn','-jvm-target','17','-d',output,*KOTLIN,'Counted.kt',src])
        plain=run([*launch,'plain']).splitlines()
        counted=run([*launch,'count']).splitlines()
        assert plain[-1].startswith('total=') and counted[-1]==plain[-1], 'synthetic output trace changed'
        assert [re.sub(r' constructors=\d+ methods=\d+','',s) for s in plain[:-1]]==[
            re.sub(r' constructors=\d+ methods=\d+','',s) for s in counted[:-1]],'different row events'
        print(*counted[:-1],sep='\n')
        print('PASS exact same raw/counter trace',plain[-1].split()[0],
              hashlib.sha256(plain[-1].encode()).hexdigest(),flush=True)
        return modern

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source',type=Path,default=Path(__file__).resolve().parents[2]/REL/MAIN)
    parser.add_argument('--baseline',type=Path)
    parser.add_argument('--kotlin-lib',type=Path)
    args=parser.parse_args()
    if not __debug__:raise SystemExit('Run without -O so all checks are active')
    if args.baseline and replay(args.baseline,args.kotlin_lib):
        raise AssertionError('A legacy baseline is required')
    if not replay(args.source,args.kotlin_lib):
        raise AssertionError('Expected mergeBubbleApps and the new callback contract')
if __name__=='__main__':main()
