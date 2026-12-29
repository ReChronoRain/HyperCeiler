#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Exercise the production BeautyLightAuto.kt on the JVM with fake Android hook APIs.

Run python3 tests/os4-apps/beauty_light_auto.py [path/to/BeautyLightAuto.kt]
Requires JDK 17+ and kotlinc. For a local Kotlin compiler distribution bundled
with Gradle, use --kotlin-lib /path/to/gradle/lib. No APK, device or network.
"""
import argparse
from pathlib import Path
import shutil
import subprocess
import tempfile

FIXTURES = {
"PrefsBridge.kt": """
package com.sevtinge.hyperceiler.common.utils
object PrefsBridge {
    var face = false
    var auto = false
    fun getBoolean(key: String): Boolean = when (key) {
        "security_center_beauty_face" -> face
        "security_center_beauty_light_auto" -> auto
        else -> error("Unexpected preference: $key")
    }
}
""",
"Utility.kt": """
package com.miui.gamebooster.utils
object Utility {
    @JvmStatic fun auto() = false
    @JvmStatic fun other() = false
    @JvmStatic fun wrongArg(n: Int) = n != 0
    @JvmStatic fun wrongType() = 0
    fun instance() = false
}
""",
"Hook.kt": """
package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import java.lang.reflect.Method
val installed = mutableListOf<Method>()
class Factory(private val method: Method) {
    fun returnConstant(value: Boolean) {
        check(value) { "Do not suppress native support" }
        installed += method
    }
}
fun Method.createHook(block: Factory.() -> Unit) { Factory(this).block() }
""",
"Data.kt": """
package org.luckypray.dexkit
import java.lang.reflect.Method
data class Candidate(
    val method: Method,
    val strings: Set<String> = setOf("taoyao"),
    val fields: Set<String> = setOf("Landroid/os/Build;->DEVICE:Ljava/lang/String;"),
    val caller: String = "com.miui.gamebooster.beauty.BeautySettingsFragment",
    val callerName: String = "onCreatePreferences"
)
class Matcher {
    var paramCount: Int? = null
    var returnType: String? = null
    var name: String? = null
    var declaredClass: String? = null
    var parameters: List<String>? = null
    val strings = mutableSetOf<String>()
    val fields = mutableSetOf<String>()
    val callers = mutableListOf<Matcher>()
    fun paramTypes(vararg types: String) { parameters = types.toList() }
    fun usingEqStrings(vararg values: String) { strings.addAll(values) }
    fun addUsingField(value: String) { fields += value }
    fun callerMethods(block: Matcher.() -> Unit) { block() }
    fun add(block: Matcher.() -> Unit) { callers += Matcher().apply(block) }
    fun matches(c: Candidate): Boolean {
        val m = c.method
        return (paramCount == null || paramCount == m.parameterCount) &&
            (returnType == null || returnType == m.returnType.name) &&
            c.strings.containsAll(strings) && c.fields.containsAll(fields) &&
            callers.all {
                it.declaredClass == c.caller && it.name == c.callerName &&
                it.returnType == "void" &&
                it.parameters == listOf("android.os.Bundle", "java.lang.String")
            }
    }
}
class Query {
    val matcher = Matcher()
    fun matcher(block: Matcher.() -> Unit) { matcher.block() }
}
class DexKitBridge {
    var data: List<Candidate> = emptyList()
    fun findMethod(block: Query.() -> Unit): List<Method> {
        val query = Query().apply(block)
        return data.filter(query.matcher::matches).map { it.method }
    }
}
""",
"BaseHook.kt": """
package com.sevtinge.hyperceiler.libhook.base
import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Method
abstract class BaseHook {
    protected abstract fun useDexKit(): Boolean
    protected abstract fun initDexKit(): Boolean
    abstract fun init()
    val bridge = DexKitBridge()
    val keys = mutableSetOf<String>()
    @Suppress("UNCHECKED_CAST")
    protected fun <T> optionalMemberList(key: String, finder: (DexKitBridge) -> List<Method>): List<T> {
        check(key != "superWirelessCharge" && keys.add(key)) { "Colliding or stale cache key" }
        return finder(bridge) as List<T>
    }
    fun prepare(): Boolean { keys.clear(); check(useDexKit()); return initDexKit() }
}
""",
"Test.kt": """
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.beauty.BeautyLightAuto as Rule
import com.miui.gamebooster.utils.Utility
import org.luckypray.dexkit.Candidate
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.installed
import java.lang.reflect.Method

object Face {
    @JvmStatic fun supported() = true
    @JvmStatic fun unrelated() = false
}

fun main() {
    val util = Utility::class.java
    val auto = Candidate(util.getMethod("auto"))
    val face = Candidate(Face::class.java.getMethod("supported"),
        setOf("taoyao","persist.vendor.vcb.ability"),setOf("Lmiui/os/Build;->DEVICE:Ljava/lang/String;"))
    val noise = listOf(auto.copy(strings=setOf("taoyaoPlus")),
        auto.copy(fields=emptySet()), auto.copy(caller="other.Fragment"),
        auto.copy(callerName="onResume"), face.copy(strings=setOf("taoyao")),
        face.copy(caller="other.Fragment"), auto.copy(method=util.getMethod("wrongType")),
        auto.copy(method=util.getMethod("wrongArg", Int::class.javaPrimitiveType)))
    var passed = 0
    fun test(flags: Int, data: List<Candidate>, vararg expected: Method) {
        installed.clear()
        Rule.bridge.data=data
        PrefsBridge.face = flags and 1 != 0
        PrefsBridge.auto = flags and 2 != 0
        val ready = Rule.prepare()
        check(ready == expected.isNotEmpty())
        // Simulate a stale init call even if there were no matches on reload.
        Rule.init()
        check(installed.size == expected.size && installed.toSet() == expected.toSet()) {
            "case $passed flags=$flags installed=$installed expected=${expected.toList()}"
        }
        passed++
    }
    for (targets in listOf(listOf(face,auto),listOf(auto,face)+noise)) {
        test(3,targets,face.method,auto.method)
        test(0,targets)
        test(2,targets,auto.method)
        test(1,targets,face.method)
    }
    test(3,listOf(face),face.method)
    test(3,listOf(auto),auto.method)
    test(3,listOf(auto,face,auto.copy(method=util.getMethod("other"))),face.method)
    test(3,listOf(auto,face,face.copy(method=Face::class.java.getMethod("unrelated"))),auto.method)
    test(2,listOf(auto.copy(method=util.getMethod("instance"))))
    test(2,listOf(auto.copy(method=Face::class.java.getMethod("unrelated"))))
    test(3,noise)
    test(3,emptyList())
    println("BeautyLightAuto: $passed JVM tests passed")
}
"""
}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, nargs="?")
    parser.add_argument("--kotlin-lib", type=Path)
    args = parser.parse_args()
    target = args.source
    if target is None:
        root = Path(__file__).resolve().parents[2]
        matches = list(root.glob("**/src/main/**/securitycenter/beauty/BeautyLightAuto.kt"))
        if len(matches) != 1:
            parser.error("Specify the path to BeautyLightAuto.kt")
        target = matches[0]
    with tempfile.TemporaryDirectory() as work:
        path = Path(work)
        files = [target.resolve(strict=True)]
        for name, source in FIXTURES.items():
            fixture = path / name
            fixture.write_text(source, encoding="utf8")
            files.append(fixture)
        if args.kotlin_lib:
            lib = args.kotlin_lib.resolve(strict=True)
            compiler = ["java", "-cp", str(lib / "*"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                        "-no-stdlib", "-no-reflect", "-classpath", str(next(lib.glob("kotlin-stdlib-[0-9]*.jar")))]
            out = path / "classes"
            import os
            run = ["java", "-cp", str(out) + os.pathsep + str(lib / "*"), "TestKt"]
        else:
            compiler = [shutil.which("kotlinc") or "kotlinc", "-include-runtime"]
            out = path / "tests.jar"
            run = ["java", "-jar", out]
        subprocess.run([*compiler, "-jvm-target", "17", "-d", out, *files], cwd=work, check=True)
        subprocess.run(run, cwd=work, check=True)

if __name__ == "__main__":
    main()
