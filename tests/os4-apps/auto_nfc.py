"""用主机替身执行自动 NFC 的实际生命周期回调。需要 JDK 和 Kotlin 编译器。"""
import os
from pathlib import Path
import re
import subprocess
import tempfile

RULE = (Path(__file__).resolve().parents[2] / "library/libhook/src/main/java/com/sevtinge/"
        "hyperceiler/libhook/rules/tsmclient/AutoNfc.kt")

FIXTURES = """
package android.app
open class Activity {
    val applicationContext = this
    var isFinishing = false
    var isDestroyed = false
}

package android.widget
class Toast {
    fun show() { count++ }
    companion object {
        const val LENGTH_SHORT = 0
        var count = 0
        fun makeText(context: Any, text: String, duration: Int) = Toast()
    }
}

package android.nfc
class NfcAdapter {
    companion object {
        const val STATE_OFF = 1
        val adapter = NfcAdapter()
        fun getDefaultAdapter(context: Any) = adapter
    }
    var state = STATE_OFF
    var allowed = true
    var opens = 0
    var closes = 0
    val isEnabled get() = state == 3
}

package android.os
object Looper { fun getMainLooper() = this }
class Handler(looper: Looper) {
    companion object {
        val pending = mutableListOf<Runnable>()
        fun advance() { repeat(16) { pending.removeFirstOrNull()?.run() } }
    }
    fun postDelayed(r: Runnable, delay: Long) = pending.add(r)
    fun removeCallbacks(r: Runnable) { pending.removeAll { it === r } }
}

package com.sevtinge.hyperceiler.libhook
object R {
    object string {
        const val tsmclient_nfc_turning_on = 1
        const val tsmclient_nfc_turn_on_manually = 2
        const val tsmclient_nfc_turn_on_failed = 3
    }
}

package com.sevtinge.hyperceiler.libhook.base
abstract class BaseHook {
    abstract fun init()
    companion object {
        lateinit var cleanup: Runnable
        fun registerHotReloadCleanup(task: Runnable) { cleanup = task }
        fun setResReplacement(pkg: String, type: String, name: String, id: Int) {}
    }
}

package com.sevtinge.hyperceiler.libhook.utils.hookapi.tool
object AppsTool {
    fun getModuleRes(context: Any) = this
    fun getString(id: Int) = "提示"
}

package io.github.lingqiqi5211.ezhooktool.core
fun Any.callMethod(name: String) { javaClass.getMethod(name).invoke(this) }

package io.github.lingqiqi5211.ezhooktool.xposed.dsl
class Param(val thisObject: Any)
val hooks = mutableMapOf<String, (Param) -> Unit>()
fun Class<*>.afterHookMethod(name: String, action: (Param) -> Unit) { hooks[name] = action }
fun Class<*>.beforeHookMethod(name: String, action: (Param) -> Unit) { hooks[name] = action }

package org.lsposed.hiddenapibypass
import android.nfc.NfcAdapter
object HiddenApiBypass {
    fun invoke(type: Class<*>, n: NfcAdapter, method: String): Any = when (method) {
        "getAdapterState" -> n.state
        "enable" -> { n.opens++; n.allowed }
        "disable" -> { n.closes++; n.state = NfcAdapter.STATE_OFF; true }
        else -> error(method)
    }
}

package com.miui.tsmclient.entity
class CTAHelper { var checks = 0; fun check() { checks++ } }

package com.miui.tsmclient.ui.quick
class DoubleClickActivity : android.app.Activity() {
    val helper = com.miui.tsmclient.entity.CTAHelper()
    var newIntent = true
}
"""

TEST = """
import android.app.Activity
import android.nfc.NfcAdapter.Companion.adapter
import android.os.Handler
import android.widget.Toast
import com.miui.tsmclient.ui.quick.DoubleClickActivity as Card
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.tsmclient.AutoNfc
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*

fun Activity.start() = hooks.getValue("onStart")(Param(this))
fun Activity.stop() = hooks.getValue("onStop")(Param(this))

fun main() {
    AutoNfc.init()
    Activity().apply { start(); stop() }
    for (state in 2..4) {
        adapter.state = state
        Card().apply { start(); stop() }
    }
    check(adapter.opens == 0 && adapter.closes == 0)

    adapter.state = 1
    val a = Card()
    val b = Card()
    a.start(); b.start(); a.stop()
    check(adapter.opens == 1 && adapter.closes == 0)
    adapter.state = 3
    Handler.advance()
    check(a.helper.checks == 0 && b.helper.checks == 1 && b.newIntent)
    b.stop(); b.stop()
    check(adapter.closes == 1)

    a.start(); a.stop()
    check(adapter.closes == 2 && Handler.pending.isEmpty())
    a.start(); Handler.advance(); a.stop()
    check(a.helper.checks == 0 && Toast.count == 1 && adapter.closes == 2)
    adapter.allowed = false
    a.start(); a.stop()
    check(adapter.closes == 2 && Toast.count == 2)
    adapter.allowed = true
    a.start(); BaseHook.cleanup.run(); a.start()
    check(adapter.closes == 3 && Handler.pending.isEmpty())
    println("自动管理 NFC 主机回归通过")
}
"""


def main():
    with tempfile.TemporaryDirectory() as path:
        tmp = Path(path)
        for i, snippet in enumerate(re.split(r"(?m)(?=^package )", FIXTURES)):
            if snippet.strip():
                (tmp / f"Fixture{i}.kt").write_text(snippet, encoding="utf-8")
        (tmp / "Test.kt").write_text(TEST, encoding="utf-8")
        jar = tmp / "test.jar"
        files = [RULE, *tmp.glob("*.kt")]
        if "GRADLE_HOME" in os.environ and "KOTLINC" not in os.environ:
            lib = Path(os.environ["GRADLE_HOME"]) / "lib"
            stdlib = next(lib.glob("kotlin-stdlib-[0-9]*.jar"))
            subprocess.run(["java", "-cp", lib / "*", "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                            "-no-stdlib", "-no-reflect", "-classpath", stdlib, "-d", jar, *files],
                           check=True)
            subprocess.run(["java", "-cp", f"{jar}{os.pathsep}{stdlib}", "TestKt"], check=True)
        else:
            subprocess.run([os.getenv("KOTLINC", "kotlinc"), *files, "-include-runtime", "-d", jar],
                           check=True)
            subprocess.run(["java", "-jar", jar], check=True)


if __name__ == "__main__":
    main()
