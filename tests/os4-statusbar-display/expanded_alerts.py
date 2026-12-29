#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Exercise both production heads-up hook paths with a deterministic main queue."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

SOURCE = Path(__file__).resolve().parents[2] / ('library/libhook/src/main/java/com/sevtinge/'
    'hyperceiler/libhook/rules/systemui/controlcenter/AutoDismissExpandedPopupsHook.kt')
STUBS = """
package android.os
object Looper {
    var main = true
    fun getMainLooper() = this
    fun myLooper() = if (main) this else null
}
class Handler(looper: Looper) {
    companion object {
        var created = 0
        var reject = false
        val queue = mutableMapOf<Runnable, Long>()
        var posts = 0
        fun flush() { val tasks=queue.keys.toList(); queue.clear(); tasks.forEach { it.run() } }
    }
    init { created++ }
    fun postDelayed(r: Runnable, time: Long): Boolean {
        posts++
        if (reject) return false
        queue[r] = time
        return true
    }
    fun removeCallbacks(r: Runnable) { queue.remove(r) }
}
---
package com.sevtinge.hyperceiler.common.utils
object PrefsBridge {
    fun getInt(key:String, default:Int):Int {
        check(key=="system_ui_control_center_expand_notification_show_time" && default==45)
        return 65
    }
}
---
package com.sevtinge.hyperceiler.libhook.base
abstract class BaseHook { abstract fun init() }
---
package com.sevtinge.hyperceiler.libhook.utils.api
object DeviceHelper { object System {
    var modern=true
    fun isMoreAndroidVersion(api:Int) = modern
} }
---
package io.github.lingqiqi5211.ezhooktool.xposed.common
class HookParam(val thisObject:Any,val args:Array<Any?> = emptyArray(),
    val hasThrowable:Boolean=false,val isSkipped:Boolean=false)
---
package io.github.lingqiqi5211.ezhooktool.core
class Item(val data: MutableMap<String,Any> = mutableMapOf())
fun Any?.callMethodOrNull(key:String,vararg args:Any?)=(this as Item).data[key]
fun Any?.callMethod(key:String,vararg args:Any?)=callMethodOrNull(key,*args)
class Query(val owner:String) { fun name(value:String) {
    check(if (owner.endsWith("Presenter")) value=="onExpandClicked" else value=="updateEntry")
} }
fun loadClass(n:String)=Query(n)
fun Query.findMethod(op:Query.()->Unit)=apply(op)
fun Query.findAllMethods(op:Query.()->Unit)=apply(op)
---
package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import io.github.lingqiqi5211.ezhooktool.core.*
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
fun Any?.getObjectFieldOrNull(key:String)=(this as Item).data[key]
fun Any?.getObjectField(key:String)=getObjectFieldOrNull(key)
fun Any?.getBooleanFieldOrNull(key:String)=getObjectFieldOrNull(key) as? Boolean
fun Any?.getBooleanField(key:String)=getBooleanFieldOrNull(key)!!
lateinit var update:(HookParam)->Unit
lateinit var click:(HookParam)->Unit
fun Query.createAfterHook(fn:(HookParam)->Unit) { update=fn }
class Block { fun after(fn:(HookParam)->Unit) { click=fn } }
fun Query.createHooks(fn:Block.()->Unit) { Block().fn() }
---
package test
import android.os.*
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.AutoDismissExpandedPopupsHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper
import io.github.lingqiqi5211.ezhooktool.core.*
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*

fun obj(vararg fields:Pair<String,Any>)=Item(mutableMapOf(*fields))
fun main(args:Array<String>) {
    val legacy = args.contains("old")
    val modern = !args.contains("api35")
    DeviceHelper.System.modern=modern
    AutoDismissExpandedPopupsHook.init()
    val expanded=if (modern) "mExpanded" else "expanded"
    val replying=if (modern) "mRemoteInputActive" else "remoteInputActive"
    val removal=if (modern) "mRemoveRunnable" else "mRemoveAlertRunnable"
    val entry=obj("isRowPinned" to true,"mKey" to "sample")
    val adapter=obj("getEntry" to entry,"getKey" to "sample")
    var count=0
    val action=Runnable { count++ }
    val head=obj(expanded to true,replying to false,"mEntry" to entry,removal to action,"extended" to false)
    val keyguard=obj("mShowing" to false)
    val presenter=obj("mKeyguardStateController" to keyguard,"mHeadsUpManager" to obj("getHeadsUpEntry" to head))
    fun refresh()=update(HookParam(head))
    fun expand(on:Boolean)=click(HookParam(presenter,if (modern) arrayOf(null,adapter,on) else arrayOf(entry,on)))
    repeat(100) { refresh(); expand(true) }
    println("modern="+modern+" handlers="+Handler.created+" posts="+Handler.posts)
    check(Handler.posts==if (legacy) 200 else 1)
    check(Handler.created==if (legacy) 200 else 1)
    if (legacy) return
    check(Handler.queue.values.single()==6500L)
    val stale=Handler.queue.keys.single()
    head.data[replying]=true;refresh()
    stale.run();check(count==0 && Handler.queue.isEmpty())
    head.data[replying]=false;refresh();head.data[replying]=true
    Handler.flush();check(count==0)
    head.data[replying]=false;refresh();head.data["mEntry"]=obj()
    Handler.flush();check(count==0)
    head.data["mEntry"]=entry;refresh();entry.data["isRowPinned"]=false
    Handler.flush();check(count==0)
    entry.data["isRowPinned"]=true;refresh();expand(false);check(Handler.queue.isEmpty())
    head.data["extended"]=true;refresh();expand(true);check(Handler.queue.values.single()==10000L)
    Handler.flush();check(count==1)
    head.data[expanded]=false;refresh();check(Handler.queue.isEmpty())
    head.data[expanded]=true;refresh();head.data[removal]="unsupported";Handler.flush();refresh()
    check(count==1 && Handler.queue.isEmpty())
    head.data[removal]=action;keyguard.data["mShowing"]=true;expand(true)
    click(HookParam(presenter,arrayOf(null,adapter,"bad")))
    update(HookParam(head,hasThrowable=true));update(HookParam(head,isSkipped=true))
    check(Handler.queue.isEmpty())
    Looper.main=false;refresh();Looper.main=true;check(Handler.queue.isEmpty())
    Handler.reject=true;refresh();check(Handler.queue.isEmpty())
    Handler.reject=false;refresh()
    val other=obj(*head.data.map { it.key to it.value }.toTypedArray())
    other.data[removal]=Runnable{count+=10}
    update(HookParam(other))
    check(Handler.queue.size==2)
    Handler.flush();check(count==12)
    println("PASS reply, reuse, unpin, cancel, stale callback, extension, lock, invalid type, queue failure and parallel rows")
}
"""

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--legacy', type=Path, help='path to the unmodified production file for comparison')
    old = parser.parse_args().legacy
    kotlin = Path(os.environ['KOTLIN_HOME'])
    with tempfile.TemporaryDirectory() as tmp:
        d = Path(tmp)
        for i, block in enumerate(STUBS.split('\n---\n')):
            (d/f'Stub{i}.kt').write_text(block, encoding='utf8')
        jar = d/'test.jar'
        subprocess.run(['java', '-cp', kotlin/'lib/*', 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
            '-kotlin-home', kotlin, '-jvm-target', '17', '-include-runtime', '-d', jar,
            old or SOURCE, *d.glob('*.kt')], check=True)
        for api in ['api35', 'api37']:
            subprocess.run(['java', '-jar', jar, api, *(['old'] if old else [])], check=True)

if __name__ == '__main__':
    main()
