# SPDX-License-Identifier: AGPL-3.0-or-later
"""Ensure a preference read cannot receive a result of the wrong Android type."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/securitycenter/other/NoLowBatteryWarning.kt"
STUBS = {
    "Settings.kt": """package android.provider
object Settings { class System }
""",
    "HookParam.kt": """package io.github.lingqiqi5211.ezhooktool.xposed.common
class HookParam(val args: Array<out Any?>) {
    val untouched = Any()
    var result: Any? = untouched
}
""",
    "Method.kt": """package io.github.lingqiqi5211.ezhooktool.xposed.java
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
interface IMethodHook { fun before(param: HookParam) }
""",
    "Base.kt": """package com.sevtinge.hyperceiler.libhook.base
import android.provider.Settings
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
abstract class BaseHook {
    abstract fun init()
    val hooks = mutableMapOf<String, IMethodHook>()
    fun hookAllMethods(target: Class<*>, key: String, hook: IMethodHook) {
        check(target == Settings.System::class.java && hooks.put(key, hook) == null)
    }
}
""",
    "Trial.kt": """import com.sevtinge.hyperceiler.libhook.rules.securitycenter.other.NoLowBatteryWarning
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
fun main() {
    val hook = NoLowBatteryWarning
    hook.init()
    check(hook.hooks.keys == setOf("getString", "getInt"))
    val flag = "low_battery_dialog_disabled"
    val sound = "low_battery_sound"
    for ((method, callback) in hook.hooks) {
        for (key in listOf(flag, sound, flag + "_other", "vr_mode", "", null, 7)) {
            for (args in listOf(arrayOf<Any?>(null, key), arrayOf<Any?>(null, key, 0))) {
                val call = HookParam(args)
                callback.before(call)
                when {
                    method == "getInt" && key == flag -> check(call.result == 1)
                    method == "getString" && key == sound -> check(call.result == null)
                    else -> check(call.result === call.untouched) { "Unexpected override for $method, $key" }
                }
            }
        }
        val short = HookParam(emptyArray<Any>())
        callback.before(short)
        check(short.result === short.untouched)
    }
    println("PASS 30 low battery accessor, key and result type cases")
}
"""
}

if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as tmp:
        for name, content in STUBS.items():
            (Path(tmp) / name).write_text(content, encoding="utf8")
        subprocess.run(["kotlinc", str(SOURCE), *STUBS, "-include-runtime", "-d", "trial.jar"],
                       cwd=tmp, check=True)
        subprocess.run(["java", "-jar", "trial.jar"], cwd=tmp, check=True)
