#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Host tests of display-only mobile flags and OS4 Flow getter installation."""
from pathlib import Path
import argparse, json, os, subprocess, tempfile

ROOT = Path(__file__).resolve().parents[2]
KOTLIN = """
package com.sevtinge.hyperceiler.common.utils
object PrefsBridge {
    var mask=0
    fun getBoolean(key:String)=when(key){
        "system_ui_status_bar_icon_vowifi"->mask and 1 != 0
        "system_ui_status_bar_icon_volte"->mask and 2 != 0
        else->error(key)
    }
}
---
package com.sevtinge.hyperceiler.libhook.base
abstract class BaseHook {
    abstract fun init()
    companion object {
        var config:Class<*>?=null
        var policy:Class<*>?=null
        fun findClassIfExists(name:String)=when(name){
            "com.miui.interfaces.IOperatorCustomizedPolicy\\$OperatorConfig"->config
            "com.android.systemui.MiuiOperatorCustomizedPolicy"->policy
            else->error(name)
        }
    }
}
---
package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import java.lang.reflect.Executable
class Value(val thisObject: Any?,val result: Any?,val isSkipped:Boolean=false,val hasThrowable:Boolean=false)
class Handle(val source:Executable){
    var action:((Value)->Unit)?=null
    var emitted:Any?=null
    fun after(cb:(Value)->Unit){ action=cb }
    fun returnConstant(x:Any){ emitted=x }
    fun unhook(){check(active.remove(this))}
}
val active=mutableListOf<Handle>()
var fault=0
fun Executable.createHook(body:Handle.()->Unit):Handle?{
    if (fault>0 && active.size+1==fault) return null
    if (fault<0 && active.size+1==-fault) error("registration")
    return Handle(this).apply(body).also{ active.add(it) }
}
---
package kotlinx.coroutines.flow
interface Flow
class StateFlow(val value:Boolean):Flow
---
package probe
import kotlinx.coroutines.flow.*
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all.HideVoWiFiIcon
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*

class Modern private constructor(){
    @JvmField var hideVowifi=false
    @JvmField var hideVolte=false
    @JvmField var hideNationalRoaming=false
    companion object { fun make()=Modern::class.java.getDeclaredConstructor().apply { isAccessible=true }.newInstance() }
}
class Legacy {
    @JvmField var hideVowifi=false
    @JvmField var hideVolte=true
}
class Producer {
    fun getMiuiOperatorConfig(slot:Int)=Modern.make()
    fun getMiuiOperatorConfig(arg:String)=Modern.make()
}
class Incomplete {
    @JvmField var hideVowifi=false
    @JvmField var hideVolte="unrelated"
}
class Other { fun getMiuiOperatorConfig(slot:Int)=Any() }
class Mobile {
    fun getSmallRoamVisible():Flow=StateFlow(true)
    fun getMobileRoamVisible():Flow=StateFlow(true)
}
class Bad {
    fun getSmallRoamVisible():Flow=StateFlow(true)
    fun getMobileRoamVisible():String="bad"
}
class Install(private val target:Class<*>) {
    var roamingGettersInstalled=false
    fun newStateFlow(value:Boolean):Any=StateFlow(value)
    fun loadClass(s:String):Class<*>{
        check(s=="com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.MiuiMobileIconVMImpl")
        return target
    }
    fun run()=installRoamingGetters()
    // ACTUAL_ROAM
}
fun main(){
    for(mask in 0..3)for(initial in 0..3){
        active.clear()
        BaseHook.config=Modern::class.java; BaseHook.policy=Producer::class.java
        PrefsBridge.mask=mask
        HideVoWiFiIcon.init()
        if(mask==0){check(active.isEmpty());continue}
        val hook=active.single()
        check(hook.source.name=="getMiuiOperatorConfig" && hook.source.parameterTypes.single()==Int::class.javaPrimitiveType)
        val v=Modern.make()
        hook.action!!(Value(null,v,true,false));hook.action!!(Value(null,v,false,true))
        check(!v.hideVowifi && !v.hideVolte)
        hook.action!!(Value(null,null));hook.action!!(Value(null,Any()))
        v.hideVowifi=initial and 1 != 0;v.hideVolte=initial and 2 != 0
        hook.action!!(Value(null,v))
        check(v.hideVowifi==((initial or mask) and 1 != 0))
        check(v.hideVolte==((initial or mask) and 2 != 0))
        check(!v.hideNationalRoaming)
    }
    active.clear()
    BaseHook.config=Modern::class.java;BaseHook.policy=Other::class.java
    HideVoWiFiIcon.init();check(active.isEmpty())
    BaseHook.policy=null;HideVoWiFiIcon.init();check(active.isEmpty())
    BaseHook.config=null;HideVoWiFiIcon.init();check(active.isEmpty())
    BaseHook.config=Legacy::class.java;PrefsBridge.mask=1
    HideVoWiFiIcon.init()
    val item=Legacy()
    active.single().action!!(Value(item,null))
    check(item.hideVowifi && item.hideVolte)
    active.clear()
    BaseHook.config=Incomplete::class.java
    PrefsBridge.mask=2
    HideVoWiFiIcon.init()
    check(active.isEmpty())
    PrefsBridge.mask=3
    HideVoWiFiIcon.init()
    val partial=Incomplete()
    active.single().action!!(Value(partial,null))
    check(partial.hideVowifi && partial.hideVolte=="unrelated")
    active.clear()
    for(n in listOf(-2,-1,1,2)){
        fault=n
        val installer=Install(Mobile::class.java)
        check(runCatching{installer.run()}.isFailure && active.isEmpty() && !installer.roamingGettersInstalled)
    }
    fault=0
    for(c in listOf(Bad::class.java,Any::class.java)){
        val installer=Install(c)
        check(runCatching{installer.run()}.isFailure && active.isEmpty() && !installer.roamingGettersInstalled)
    }
    val installer=Install(Mobile::class.java)
    installer.run()
    check(installer.roamingGettersInstalled)
    check(active.map{it.source.name}==listOf("getSmallRoamVisible","getMobileRoamVisible"))
    check(active.all{!(it.emitted as StateFlow).value && it.source.parameterCount==0})
    println("PASS 16 original/selected combinations, skips, missing config, wrong factory, legacy ctor, 4 rollback cases, Flow signature/false")
}
"""

def verify(index):
    classes=json.loads(index.read_bytes())['classes']
    op='com.miui.interfaces.IOperatorCustomizedPolicy$OperatorConfig'
    c=classes[op]
    assert all(x['name']!='<init>' for x in c['methods'])
    assert all(any(x['name']==key and x['type']=='Z' and x['flags']==1 for x in c['fields']) for key in ['hideVolte','hideVowifi'])
    def method(c,n,d):
        m,=[x for x in classes[c]['methods'] if x['name']==n and x['descriptor']==d]
        assert m['code_offset'] and not m['flags']&8
    method('com.android.systemui.MiuiOperatorCustomizedPolicy','getMiuiOperatorConfig','(I)L'+op.replace('.','/')+';')
    owner='com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.MiuiMobileIconVMImpl'
    for name in ['SmallRoamVisible','MobileRoamVisible']:
        method(owner,'get'+name,'()Lkotlinx/coroutines/flow/Flow;')
        assert any(x['name']==name[:1].lower()+name[1:] and x['type']=='Lkotlinx/coroutines/flow/internal/ChannelFlowTransformLatest;' for x in classes[owner]['fields'])
    assert not any(x['name']=='$transform$inlined$1' for x in classes['kotlinx.coroutines.flow.internal.ChannelFlowTransformLatest']['fields'])
    print('PASS targeted OS4 schema',index.name)

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--dex-index',action='append',default=[],type=Path)
    parser.add_argument('--root', default=ROOT, type=Path)
    args=parser.parse_args()
    for index in args.dex_index:verify(index)
    directory=args.root/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui/statusbar'
    vo,roam=directory/'icon/all/HideVoWiFiIcon.kt',directory/'mobile/MobilePublicHookV.kt'
    code=roam.read_text(encoding='utf8')
    assert 'if (hideRoaming && !roamingGettersInstalled)' in code
    assert 'runCatching { installRoamingGetters() }' in code
    start=code.index('    private fun installRoamingGetters()')
    end=code.index('\n    }',start)+6
    kotlin=Path(os.environ['KOTLIN_HOME'])
    with tempfile.TemporaryDirectory() as temp:
        d=Path(temp)
        for i,x in enumerate(KOTLIN.replace('// ACTUAL_ROAM',code[start:end]).split('\n---\n')):
            (d/f'Test{i}.kt').write_text(x,encoding='utf8')
        jar=d/'test.jar'
        subprocess.run(['java','-cp',kotlin/'lib/*','org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-kotlin-home',kotlin,
            '-jvm-target','17','-include-runtime','-d',jar,vo,*d.glob('*.kt')],check=True)
        subprocess.run(['java','-jar',jar],check=True)
if __name__=='__main__':main()
