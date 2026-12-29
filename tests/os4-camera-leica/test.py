#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Compile unmodified UnlockLeica.kt with isolated query and hook doubles.
The DEX-side assertions are in CheckLeicaTint.java. JDK 17+ and Kotlin only.
"""
from pathlib import Path
import argparse, os, subprocess, tempfile

fixtures = {
    "Log.kt": """package com.sevtinge.hyperceiler.common.log
object XposedLog { fun d(vararg args: String) {} }
""",
    "Tool.kt": """package com.sevtinge.hyperceiler.libhook.utils.hookapi.tool
object AppsTool {
    var reads = 0
    fun getPackageVersionCode(arg: Int): Int { reads++; return arg }
}
""",
    "Peer.kt": """package io.github.lingqiqi5211.ezhooktool.core
import com.sevtinge.hyperceiler.libhook.base.Run
class Lookup { var target = ""; fun name(s: String) { target = s } }
fun Class<*>.findMethod(block: Lookup.() -> Unit): java.lang.reflect.Method {
    Run.peerLookups++
    return getDeclaredMethod(Lookup().apply(block).target)
}
""",
    "Hooks.kt": """package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import java.lang.reflect.Method
import com.sevtinge.hyperceiler.libhook.base.Run
class Policy(val method: Method) {
    fun returnConstant(value: Any) {
        check(value == true || (value == 0 && method.name == "legacy"))
        Run.hooks.add(method.declaringClass.simpleName + "." + method.name)
    }
}
fun Method.createHook(block: Policy.() -> Unit) { Policy(this).block() }
fun List<Method>.createHooks(block: Policy.() -> Unit) { forEach { it.createHook(block) } }
""",
    "Base.kt": """package com.sevtinge.hyperceiler.libhook.base
import java.lang.reflect.Method
object Run {
    val hooks = mutableListOf<String>()
    var peerLookups = 0
    var queries = 0
    var version = 0
    var variant = ""
}
class Fixtures {
    fun marked() = true
    fun other() = true
    fun legacy() = 0
    fun v4() = true
    fun u4() = false
    fun F3() = true
    fun E3() = false
}
class Child { fun v4() = true; fun F3() = true }
class Node(val id: String, val invokes: List<Node> = emptyList(),
        val usingStrings: List<String> = emptyList(), val paramCount: Int = 0,
        val returnType: Class<*>? = Boolean::class.javaPrimitiveType) {
    fun get(): Method = Fixtures::class.java.getDeclaredMethod(id)
}
class Match {
    var name = ""; var superClass = ""; var returnType = ""; var paramCount = -1
    var modifiers = -1
    val strings = mutableSetOf<String>()
    val calls = mutableSetOf<String>()
    fun matcher(block: Match.() -> Unit) = block()
    fun declaredClass(block: Match.() -> Unit) = block()
    fun usingEqStrings(vararg s: String) { strings.addAll(s) }
    fun addInvoke(s: String) { calls.add(s) }
    fun addCaller(block: Match.() -> Unit) {}
    fun addAnnotation(block: Match.() -> Unit) {}
    fun elementCount(n: Int) {}
    fun usingStrings(s: String) {}
    fun anyOf(block: Match.() -> Unit) {}
    fun add(block: Match.() -> Unit) {}
    fun superClass(block: Match.() -> Unit) {}
}
class Bridge(val key: String) {
    fun findMethod(block: Match.() -> Unit): List<Node> {
        val m = Match().apply(block)
        val v = Run.version
        val gate = if (v >= 670000000) "v4" else "F3"
        if (key == "uM2") return listOf(Node("legacy"))
        if (key == "uM3") return listOf(Node(gate))
        if (key == "uML4") { check(m.name == gate); return listOf(Node(gate)) }
        check(key == "uM1")
        val second = ++Run.queries == 2
        val old = v < 670000000
        val labels = if (old) setOf("pref_tint_color", "pref_qc_camera_sharpness_key") else setOf("pref_tint_color")
        check(m.returnType == "int" && m.strings == labels && m.modifiers == if (old) 9 else -1)
        val context = "Landroid/content/Context;->getColor(I)I"
        val app = "Landroid/app/Application;->getColor(I)I"
        val global = "Lcom/xiaomi/camera/basic/Global;->getApplication()Landroid/app/Application;"
        val marked = Node("marked", usingStrings=listOf("NoMadrid"))
        val other = Node("other")
        val primary = Node("read", listOf(other,marked))
        if (!second) {
            check(m.calls == setOf(if (v in 630040000 until 640000000) context else app))
            return when (Run.variant) {
                "primary" -> listOf(primary)
                "duplicate" -> listOf(primary,primary)
                else -> emptyList()
            }
        }
        check(v in 660000000 until 670000000 && m.paramCount == 0 && m.calls == setOf(context,global))
        val reverse = Node("read", listOf(marked,other))
        return when (Run.variant) {
            "fallback" -> listOf(reverse)
            "ambiguous" -> listOf(reverse,reverse)
            "twoFlags" -> listOf(Node("read",listOf(marked,Node("other",usingStrings=listOf("NoMadrid")))))
            "arg" -> listOf(Node("read",listOf(Node("other",usingStrings=listOf("NoMadrid"),paramCount=1))))
            "integer" -> listOf(Node("read",listOf(Node("other",usingStrings=listOf("NoMadrid"),returnType=Int::class.javaPrimitiveType))))
            "unmarked" -> listOf(Node("read",listOf(other)))
            else -> emptyList()
        }
    }
}
abstract class BaseHook {
    val TAG = "fixture"
    val packageName = "example.invalid"
    val lpparam = Run.version
    abstract fun init()
    abstract fun initDexKit(): Boolean
    abstract fun useDexKit(): Boolean
    fun requiredMember(key: String, block: (Bridge) -> Node): Method {
        if (key == "uM1" && Run.variant == "cached") return Node("marked").get()
        return block(Bridge(key)).get()
    }
    fun requiredMemberList(key: String, block: (Bridge) -> List<Node>): List<Method> =
        block(Bridge(key)).map { Child::class.java.getDeclaredMethod(it.id) }
}
""",
    "Test.kt": """import com.sevtinge.hyperceiler.libhook.base.Run
import com.sevtinge.hyperceiler.libhook.rules.camera.UnlockLeica
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool
fun main(a: Array<String>) {
    val v = a[0].toInt()
    Run.version = v; Run.variant = a[1]
    val module = UnlockLeica
    check(module.is60Camera == (v >= 600000000))
    check(module.is63Camera == (v >= 630040000))
    check(module.is64Camera == (v >= 640000000))
    check(module.is67Camera == (v >= 670000000))
    val ok = try { module.initDexKit() } catch (_: NoSuchElementException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
    check(ok == a[2].toBoolean() && Run.queries == a[3].toInt())
    if (ok) {
        module.init()
        val cv = if (v >= 670000000) "v4" else "F3"
        val expected = mutableListOf(if (v >= 600000000) "Fixtures.marked" else "Fixtures.legacy","Fixtures."+cv)
        if (v < 660000000) expected.add("Fixtures.E3")
        expected.add("Child."+cv)
        check(Run.hooks == expected)
    }
    check(Run.peerLookups == if (ok && v < 660000000) 1 else 0)
    check(AppsTool.reads == 1)
}
"""
}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source-root', type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument('--kotlin-lib', type=Path)
    args=parser.parse_args()
    src=args.source_root.resolve()/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/camera/UnlockLeica.kt'
    cases=[(530000000,'primary',True,0)]
    for ver in [600000000,630040000,639999999,640000000,659999999,660005705,670006204]:
        cases.append((ver,'primary',True,1))
    for ver in [660000000,669999999,670006204]:
        cases.extend([(ver,'cached',True,0),(ver,'duplicate',False,1)])
    for ver in [659999999,670000000]:
        cases.append((ver,'fallback',False,1))
    for mode in ['fallback','ambiguous','twoFlags','arg','integer','unmarked','missing']:
        cases.append((660005705,mode,mode=='fallback',2))
    with tempfile.TemporaryDirectory() as temp:
        out=Path(temp)
        for name,source in fixtures.items():(out/name).write_text(source,'utf8')
        if args.kotlin_lib:
            lib=args.kotlin_lib.resolve()
            cp=str(lib/'*')
            kotlinc=['java','-cp',cp,'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect',
                     '-classpath',str(next(lib.glob('kotlin-stdlib-[0-9]*.jar')))]
            target='classes'
            run=['java','-cp','classes'+os.pathsep+cp,'TestKt']
        else:
            kotlinc=['kotlinc','-include-runtime']
            target='test.jar'
            run=['java','-jar',target]
        subprocess.run([*kotlinc,'-jvm-target','17','-d',target,*fixtures,src],cwd=out,check=True,timeout=60)
        for version,mode,ok,queries in cases:
            subprocess.run([*run,str(version),mode,str(ok).lower(),str(queries)],cwd=out,check=True,timeout=15)
        print(f'PASS {len(cases)} real UnlockLeica selection and registration checks')
if __name__=='__main__':main()
