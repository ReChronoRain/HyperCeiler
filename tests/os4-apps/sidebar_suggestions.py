# SPDX-License-Identifier: AGPL-3.0-or-later
"""离线编译手机管家侧栏规则，核对结构、过滤、分隔和回退行为。需要 JDK 17 和 Kotlin。"""
import argparse, os, subprocess, tempfile
from pathlib import Path

STUBS={
'Device.kt':"""package com.sevtinge.hyperceiler.libhook.utils.api
object DeviceHelper {
    object System { var os=4f; fun getHyperOSVersion()=os }
}
""",
'Build.kt':"""package android.os
object Build { object VERSION { var SDK_INT=37 } }
""",
'Base.kt':"""package com.sevtinge.hyperceiler.libhook.base
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.*
abstract class BaseHook {
    abstract fun init()
    abstract fun useDexKit():Boolean
    abstract fun initDexKit():Boolean
    fun <T> optionalMember(key:String, f:(DexKitBridge)->FieldData?):T?=error("仅编译")
    fun <T> optionalMemberList(key:String, f:(DexKitBridge)->MethodDataList):List<T> = error("仅编译")
}
""",
'Engine.kt':"""package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import java.lang.reflect.Method
class Call(var result:Any?, val args:Array<Any?>)
class Hook {
    var enter:(Call)->Unit = {}
    var exit:(Call)->Unit = {}
    fun before(f:(Call)->Unit){enter=f}
    fun after(f:(Call)->Unit){exit=f}
}
val active=mutableMapOf<Method,Hook>()
class Handle(val method:Method){fun unhook(){active.remove(method)}}
var reject:Method?=null
fun Method.createHook(block:Hook.()->Unit):Handle?{
    if(this==reject)return null
    check(this !in active)
    active[this]=Hook().apply(block)
    return Handle(this)
}
"""}


FIXTURES={
"Result.kt":'''package org.luckypray.dexkit.result
import java.lang.reflect.*
class ClassData(val name:String){
    val descriptor get()="L"+name.replace('.','/')+";"
    val methods=mutableListOf<MethodData>()
}
class FieldData(val descriptor:String,val actual:Field?=null){
    val readers=mutableListOf<MethodData>()
}
class UsingFieldData(val field: FieldData)
class MethodData(val descriptor:String, val declaredClass:ClassData, val actual:Method?=null){
    val modifiers=actual?.modifiers ?: Modifier.STATIC
    val name=descriptor.substringAfter("->").substringBefore("(")
    val invokes=mutableListOf<MethodData>()
    val callers=mutableListOf<MethodData>()
    val usingFields=mutableListOf<UsingFieldData>()
    val usingStrings=mutableListOf<String>()
    val opNames=mutableListOf<String>()
    init { declaredClass.methods.add(this) }
    fun call(vararg ms:MethodData) { for(m in ms){invokes.add(m);m.callers.add(this)} }
    fun field(f:FieldData)=apply {usingFields.add(UsingFieldData(f));f.readers.add(this)}
    fun text(vararg s:String)=apply {usingStrings.addAll(s)}
    fun ops(vararg s:String)=apply {opNames.addAll(s)}
}
class MethodDataList(ms:List<MethodData> = listOf()):ArrayList<MethodData>(ms)
''',
"Dex.kt":'''package org.luckypray.dexkit
import org.luckypray.dexkit.result.*
class Matcher {
    val strings=mutableListOf<String>()
    var paramCount:Int?=null
    var returnType:String?=null
    var modifiers:Int=0
    fun matcher(f:Matcher.()->Unit)=f()
    fun usingEqStrings(vararg s:String){strings.addAll(s)}
    fun paramTypes(vararg s:String){paramCount=s.size}
    fun match(m:MethodData):Boolean{
        if(!m.usingStrings.containsAll(strings) || (m.modifiers and modifiers)!=modifiers)return false
        val expected=if(returnType=="boolean"&&paramCount==1)"(Landroid/content/Context;)Z"
            else if(returnType=="java.util.List"&&paramCount==0)"()Ljava/util/List;" else error("意外签名")
        return m.descriptor.endsWith(expected)
    }
}
object DexKitBridge {
    val methods=mutableListOf<MethodData>()
    fun findMethod(f:Matcher.()->Unit)=methods.filter(Matcher().apply(f)::match)
}
''',
"Models.kt":'''package com.miui.dock.allapps
class Group {
    companion object {
        @JvmStatic @JvmSynthetic fun show(owner:Group, list:List<*>){}
        @JvmStatic @JvmSynthetic fun other(owner:Group, list:List<*>){}
    }
}
''',
"Test.kt":'''import java.lang.reflect.Method
import com.miui.dock.allapps.Group
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.HideSidebarSuggestions as Rule
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.*

class Info(@JvmField var source:Int)
class Row(val item:Info?) {
    fun read():Info?=item
    override fun toString():String=error("不允许读取应用内容")
}
class Dock {
    fun sizeRows():List<*> = emptyList<Any>()
    fun iconRows():List<*> = emptyList<Any>()
}
fun model(c:Class<*>,m:String)=c.declaredMethods.single{it.name==m}
val size=model(Dock::class.java,"sizeRows")
val icons=model(Dock::class.java,"iconRows")
val section=model(Group::class.java,"show")
fun resolve(bad:String=""):Boolean{
    active.clear()
    val dock=ClassData("samples.Dock")
    val rd=ClassData("samples.Row")
    val info=ClassData("Info")
    val field=FieldData("LInfo;->source:I",Info::class.java.getField("source"))
    val origin=if(bad=="marker")"uid" else ", from='"
    MethodData("LInfo;->toString()Ljava/lang/String;",info).field(field).text("AppInfo{uid=",origin)
    val height=MethodData("Lsample/Dock;->height()Ljava/util/List;",dock,size)
        .text("GDAppManager","getDockAppsForNewDockHeight hadLoadFinished: ").field(field)
    val list=MethodData("Lsample/Dock;->list()Ljava/util/List;",dock,icons)
        .text("cache.dock_app_list","pkg_icon://").field(field)
    val guard=MethodData("Lsample/Config;->read(Landroid/content/Context;)Z",dock).text("toolbox_show_recommend")
    val ctor=MethodData("Lsample/Row;-><init>(LInfo;)V",rd)
    val unwrap=MethodData("Lsample/Row;->read()LInfo;",rd,model(Row::class.java,"read")).ops("iget-object","return-object")
    height.call(ctor,guard);list.call(guard,ctor)
    if(bad=="getter")unwrap.opNames.add("invoke")
    val box=ClassData("com.miui.gamebooster.windowmanager.newbox.Sample")
    val use=MethodData("LUse;->fill()V",box)
    use.call(list,height)
    if(bad=="foreign")MethodData("LExtra;->use()V",rd).call(list)
    if(bad=="foreignHeight")MethodData("LExtra;->size()V",rd).call(height)
    val owner=ClassData("com.miui.dock.allapps.Group")
    fun task(label:String):MethodData{
        val type=ClassData(owner.name+label)
        return MethodData(type.descriptor+"->invokeSuspend(Ljava/lang/Object;)Ljava/lang/Object;",type)
    }
    val load=task("Load").text("loadContent: allAppList size = ","loadContent: shortcutList size = ")
    val build=task("Build").text("AppsViewModel","buildContent: app = ")
    val edit=task("Edit")
    val search=task("Search")
    val update=task("Update")
    load.call(guard)
    for(n in listOf("all","recommend","shortcuts")){
        val f=FieldData(owner.descriptor+"->"+n+":Ljava/util/List;")
        val read=MethodData(owner.descriptor+"->"+n+"("+owner.descriptor+")Ljava/util/List;",owner)
            .field(f).ops("iget-object","return-object")
        val write=MethodData(owner.descriptor+"->set"+n+"("+owner.descriptor+"Ljava/util/List;)V",owner,
                if(n=="recommend")section else model(Group::class.java,"other"))
            .field(f).ops("iput-object","return-void")
        load.call(write,read,read);build.call(read,read);edit.call(read)
        if(n!="recommend"){search.call(read);update.call(read)}
        if(n=="recommend"){
            if(bad=="duplicate")search.call(read)
            if(bad=="write")search.call(write)
            if(bad=="wrong")write.usingFields.clear()
        }
    }
    if(bad=="missing")load.usingStrings.clear()
    if(bad=="wrongBuild")build.usingStrings.clear()
    DexKitBridge.methods.clear()
    DexKitBridge.methods.addAll(listOf(height,list,guard))
    if (bad=="ambiguous")DexKitBridge.methods.add(guard)
    val rule=Rule()
    if(!rule.initDexKit())return false
    rule.init()
    return true
}
fun main(){
    val proc="com.miui.securitycenter:ui"
    check(Rule.supported(proc)&&!Rule.supported("com.miui.securitycenter")&&!Rule.supported(null))
    for(v in listOf(3.9f,4f,4.1f,4.9f,5f)){
        DeviceHelper.System.os=v;check(Rule.supported(proc)==(v.toInt()==4))
    }
    DeviceHelper.System.os=4f
    android.os.Build.VERSION.SDK_INT=36
    check(!Rule.supported(proc))
    android.os.Build.VERSION.SDK_INT=37
    for(bad in listOf("ambiguous","missing","wrongBuild","foreign","foreignHeight","marker","write","getter","duplicate","wrong"))
        check(!resolve(bad)&&active.isEmpty()){bad}
    for(target in listOf(size,icons,section)){
        reject=target
        check(runCatching{resolve()}.isFailure&&active.isEmpty())
    }
    reject=null
    check(resolve()&&active.keys==setOf(size,icons,section))
    val keep=Row(Info(0))
    val suggestion=Row(Info(1))
    val old=Row(null)
    val shortcut=Any()
    val input=listOf(suggestion,keep,shortcut,Row(Info(2)),old,null,keep)
    for (target in listOf(size,icons)){
        val hook=active.getValue(target)
        fun filtered(v:Any?):Any?=Call(v,emptyArray()).apply{hook.exit(this)}.result
        check(filtered(input)==listOf(keep,shortcut,old,null,keep))
        check(input.size==7&&input.first()===suggestion&&suggestion.item!!.source==1)
        val stable=listOf(keep,shortcut,old)
        check(filtered(stable)===stable && filtered(null)==null)
        check((filtered(listOf(suggestion)) as List<*>).isEmpty())
        val failed=object:AbstractList<Any>(){
            override val size=2
            override fun get(index:Int):Any=if(index==0)suggestion else throw IllegalStateException()
        }
        check(filtered(failed)===failed)
    }
    val owner=Group()
    val call=Call(null,arrayOf(owner,input))
    active.getValue(section).enter(call)
    check(call.args[0]===owner&&(call.args[1] as List<*>).isEmpty()&&input.size==7)
    val empty=Call(null,arrayOf(owner,null))
    active.getValue(section).enter(empty)
    check(empty.args[1]==null)
    println("侧栏回归通过。两类列表、分组、未知签名、版本进程、异常保留和十种拒绝案例均已检查。")
}
'''}
FIXTURES["Base.kt"]=STUBS["Base.kt"].replace('=error("仅编译")','=f(DexKitBridge)?.actual as T?').replace('= error("仅编译")','= f(DexKitBridge).map { it.actual as T }')


def run():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source",nargs="?",type=Path)
    parser.add_argument("--kotlin-lib",type=Path)
    parser.add_argument("--dexkit-jar",type=Path)
    args=parser.parse_args()
    rule=args.source or Path(__file__).resolve().parents[2]/"library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/securitycenter/sidebar/HideSidebarSuggestions.kt"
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
            print("真实 DexKit 接口编译通过")
        compile_files({**STUBS,**FIXTURES},[])
        subprocess.run(["java","-cp",os.pathsep.join([str(output),*libs]),"TestKt"],cwd=dst,check=True)

if __name__=="__main__":
    run()
