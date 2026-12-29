// SPDX-License-Identifier: AGPL-3.0-or-later
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.notes.UnlockAI
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.failSecond
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.installed

private class Old { fun isSupportAi() = false }
private class Current { fun isSupportAiText() = false }
private class Wrong { fun isSupportAiText() = 0 }
private class Ambiguous {
    fun isSupportAiText() = false
    fun isSupportAiText(value: Int) = false
}

fun main() {
    val old = "com.miui.common.tool.RomUtils"
    val current = "com.miui.notes.ai.utils.RomUtils"
    val owners = BaseHook.owners
    fun checkMode(mode: Int, expected: Map<String, Boolean>, unsupported: Boolean = false) {
        installed.clear()
        XposedLog.warnings = 0
        PrefsBridge.selected = mode
        UnlockAI.init()
        check(installed == expected)
        check(XposedLog.warnings == if (unsupported) 1 else 0)
    }
    for (mode in 1..2) checkMode(mode, emptyMap(), true) // 3.3.4.1
    owners[old] = Old::class.java
    checkMode(2, emptyMap(), true)
    checkMode(1, mapOf("isSupportAi" to true))
    for (bad in listOf(Any::class.java, Wrong::class.java, Ambiguous::class.java)) {
        owners[current] = bad
        checkMode(2, emptyMap(), true)
    }
    owners[current] = Current::class.java
    for (mode in listOf(0, -1, 3)) checkMode(mode, emptyMap())
    for (mode in 1..2) checkMode(mode, mapOf("isSupportAi" to (mode == 1), "isSupportAiText" to (mode == 2)))
    failSecond = true
    check(runCatching { checkMode(1, emptyMap()) }.isFailure && installed.isEmpty())
    failSecond = false
    owners.remove(old)
    checkMode(1, emptyMap(), true)
    checkMode(2, mapOf("isSupportAiText" to true))
    println("PASS: missing Notes targets, invalid modes, unsupported signatures, legacy behavior and rollback")
}
