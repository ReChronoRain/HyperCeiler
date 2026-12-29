#!/bin/sh
# SPDX-License-Identifier: AGPL-3.0-or-later
# 需 JDK 17 和 kotlinc，在临时目录用合成方法验证生产规则。
set -eu

root=$(dirname "$0")/../..
rule=$root/library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/securitycenter/beauty/BeautyLightAuto.kt
work=$(mktemp -d)
trap 'rm -f "$work"/*.kt "$work/test.jar" && rmdir "$work"' EXIT

cat > "$work/PrefsBridge.kt" <<'KOTLIN'
package com.sevtinge.hyperceiler.common.utils
object PrefsBridge {
    var face = false
    var auto = false
    fun getBoolean(key: String): Boolean = when (key) {
        "security_center_beauty_face" -> face
        "security_center_beauty_light_auto" -> auto
        else -> error("意外读取设置 $key")
    }
}
KOTLIN

cat > "$work/Utility.kt" <<'KOTLIN'
package com.miui.gamebooster.utils
object Utility {
    @JvmStatic fun auto() = false
    @JvmStatic fun other() = false
    @JvmStatic fun wrongArg(n: Int) = n != 0
    @JvmStatic fun wrongType() = 0
    fun instance() = false
}
KOTLIN

cat > "$work/Hook.kt" <<'KOTLIN'
package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import java.lang.reflect.Method
val installed = mutableListOf<Method>()
class Factory(private val method: Method) {
    fun returnConstant(value: Boolean) {
        check(value) { "不得关闭原生支持" }
        installed += method
    }
}
fun Method.createHook(block: Factory.() -> Unit) { Factory(this).block() }
KOTLIN

cat > "$work/Data.kt" <<'KOTLIN'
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
KOTLIN

cat > "$work/BaseHook.kt" <<'KOTLIN'
package com.sevtinge.hyperceiler.libhook.base
import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Method
abstract class BaseHook {
    protected abstract fun useDexKit(): Boolean
    protected abstract fun initDexKit(): Boolean
    abstract fun init()
    val bridge = DexKitBridge()
    val keys = mutableSetOf<String>()
    protected inline fun <reified T> optionalMemberList(key: String, finder: (DexKitBridge) -> List<Method>): List<T> {
        check(key != "superWirelessCharge" && keys.add(key)) { "缓存键重复或过期" }
        return finder(bridge).map { it as T }
    }
    fun prepare(): Boolean { keys.clear(); check(useDexKit()); return initDexKit() }
}
KOTLIN

cat > "$work/Test.kt" <<'KOTLIN'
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
        check(Rule.keys.size == Integer.bitCount(flags)) { "不应查找未启用的功能" }
        // 即使未找到可用目标后仍收到初始化回调，也不能复用旧方法。
        Rule.init()
        check(installed.size == expected.size && installed.toSet() == expected.toSet()) {
            "第 $passed 组，开关 $flags，实际 $installed，预期 ${expected.toList()}"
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
    val same = auto.copy(strings = face.strings)
    test(3, listOf(same))
    test(2, listOf(auto), auto.method)
    test(0, listOf(auto))
    println("视频通话补光回归通过 $passed 组")
}
KOTLIN

kotlinc -jvm-target 17 -include-runtime -d "$work/test.jar" "$rule" "$work"/*.kt
java -jar "$work/test.jar"
