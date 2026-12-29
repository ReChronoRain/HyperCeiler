# SPDX-License-Identifier: AGPL-3.0-or-later
"""Exercise the OS4 network rules against an in-memory UI queue."""
import argparse
import os
import subprocess
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
RULE = HERE.parents[1] / "library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui/statusbar/network"
FILES = {
"View.kt": """package android.view
open class ViewGroup {
    open class LayoutParams(var width: Int, var height: Int)
}
class View {
    var parent: ViewGroup? = null
    var tag: Any? = null
    var isAttachedToWindow = false
    val resources get() = this
    val displayMetrics get() = this
    var density = 523f / 160
    var writes = 0
    var reenter: () -> Unit = {}
    var layoutParams: ViewGroup.LayoutParams? = null
        set(value) {
            check(++writes < 50)
            field = value
            reenter()
        }
}
""",
"Main.kt": """package android.os
class Looper {
    companion object {
        val main = Looper()
        var current: Looper? = main
        fun getMainLooper() = main
        fun myLooper() = current
    }
}
class Handler(val looper: Looper) {
    companion object {
        val queue = mutableListOf<Runnable>()
        fun drain() {
            check(Looper.myLooper() === Looper.main)
            while (queue.isNotEmpty()) queue.removeAt(0).run()
        }
    }
    fun removeCallbacks(r: Runnable) { queue.removeAll { it === r } }
    fun post(r: Runnable) { queue.add(r) }
}
""",
"Preferences.kt": """package android.content
class SharedPreferences {
    fun interface OnSharedPreferenceChangeListener {
        fun onSharedPreferenceChanged(source: SharedPreferences, key: String?)
    }
    val callbacks = mutableSetOf<OnSharedPreferenceChangeListener>()
    var enabled = true
    var width: Int? = 42
    private var locked = false
    fun registerOnSharedPreferenceChangeListener(c: OnSharedPreferenceChangeListener) { callbacks.add(c) }
    fun unregisterOnSharedPreferenceChangeListener(c: OnSharedPreferenceChangeListener) { callbacks.remove(c) }
    fun getBoolean(k: String, d: Boolean): Boolean {
        check(!locked && k == "prefs_key_system_ui_statusbar_network_speed_all_status_enable" && !d)
        return enabled
    }
    fun getInt(k: String, d: Int): Int {
        check(!locked && k == "prefs_key_system_ui_statusbar_network_speed_fixedcontent_width" && d == 10)
        return width ?: d
    }
    fun emit(key: String?) {
        locked = true
        callbacks.forEach { it.onSharedPreferenceChanged(this, key) }
        locked = false
    }
}
""",
"Bridge.kt": """package com.sevtinge.hyperceiler.common.utils
object PrefsBridge {
    val store = mutableMapOf<String, Any>()
    var reads = 0
    var duringRead: () -> Unit = {}
    private fun read(key: String): Any? {
        reads++
        duringRead()
        return store[key]
    }
    fun getInt(key: String, def: Int) = read(key) as? Int ?: def
    fun getBoolean(key: String) = read(key) as? Boolean ?: false
    fun getStringAsInt(key: String, def: Int) = (read(key) as? String)?.toIntOrNull() ?: def
}
""",
"OptionsTest.kt": """import android.content.SharedPreferences
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.network.NetworkSpeedOptions

fun checkOptions() {
    val owner = SharedPreferences()
    val opts = NetworkSpeedOptions()
    val key = "system_ui_statusbar_network_speed_"
    opts.observe(owner)
    opts.observe(owner)
    check(owner.callbacks.size == 1)
    val initial = opts.current()
    check(initial.threshold == 64L * 1024 && initial.icon == 2 && !initial.swap)
    owner.emit(key + "style")
    owner.emit("other_" + key + "hide")
    check(opts.current() === initial)
    val reads = PrefsBridge.reads
    for ((name, value) in listOf("hide" to true, "hide_all" to true, "hide_slow" to 2049,
            "icon" to "5", "swap_places" to true)) {
        PrefsBridge.store[key + name] = value
        owner.emit("prefs_key_" + key + name)
        owner.emit(key + name)
        check(PrefsBridge.reads == reads)
    }
    val updated = opts.current()
    check(updated.hideSlow && updated.hideTogether && updated.threshold == 2048L * 1024)
    check(updated.swap && updated.icon == 5 && updated === opts.current())
    check(PrefsBridge.reads == reads * 2)
    // Each key alone must invalidate, including changes delivered during a read.
    for (name in listOf("hide", "hide_all", "hide_slow", "icon", "swap_places")) {
        val before = opts.current()
        owner.emit(key + name)
        check(before !== opts.current())
    }
    val beforeFailure = opts.current()
    PrefsBridge.duringRead = { error("offline") }
    owner.emit(null)
    check(opts.current() === beforeFailure)
    PrefsBridge.duringRead = { PrefsBridge.duringRead = {}; owner.emit(key + "hide") }
    val first = opts.current()
    check(first !== beforeFailure && first !== opts.current())
    PrefsBridge.store.clear()
    owner.emit(null)
    val reset = opts.current()
    check(!reset.hideSlow && !reset.hideTogether && !reset.swap && reset.threshold == initial.threshold)
    opts.close()
    check(owner.callbacks.isEmpty())
    val second = SharedPreferences()
    opts.observe(second)
    PrefsBridge.store[key + "hide_slow"] = 1
    second.emit("prefs_key_" + key + "hide_slow")
    check(opts.current().threshold == 1024L)
    opts.close()
    check(second.callbacks.isEmpty())
    println("PASS OS4 speed options: coalescing, isolated changes, recovery, reload and cleanup")
}
""",
"Test.kt": """import android.view.*
import android.content.SharedPreferences
import android.os.*
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.network.NetworkSpeedWidthOS4

private class IconParams(width: Int, val gravity: Int = 19) : ViewGroup.LayoutParams(width, 117)
private const val WIDTH = "system_ui_statusbar_network_speed_fixedcontent_width"
private const val MASTER = "prefs_key_system_ui_statusbar_network_speed_all_status_enable"

fun main() {
    checkOptions()
    val prefs = SharedPreferences()
    val rule = NetworkSpeedWidthOS4(42)
    rule.observe(prefs)
    rule.observe(prefs)
    Handler.drain()
    check(prefs.callbacks.size == 1)
    val meter = View()
    rule.apply(meter)
    check(meter.writes == 0)
    meter.layoutParams = IconParams(79)
    rule.apply(meter)
    check(meter.layoutParams!!.width == 79)
    // Miui IconManager replaces the constructor's params with WRAP_CONTENT at addView.
    val native = IconParams(-2)
    meter.parent = ViewGroup()
    meter.layoutParams = native
    rule.apply(meter)
    check(native.width == -2)
    meter.isAttachedToWindow = true
    meter.reenter = { rule.apply(meter) }
    repeat(30) { rule.apply(meter) }
    check(native.width == 137 && meter.writes == 3)
    check(meter.layoutParams === native && native.height == 117 && native.gravity == 19)
    meter.density = 3f
    rule.apply(meter)
    check(native.width == 126 && meter.writes == 4)
    prefs.width = 36
    prefs.emit("other")
    check(Handler.queue.isEmpty())
    prefs.emit(WIDTH)
    prefs.emit("prefs_key_" + WIDTH)
    check(Handler.queue.size == 1 && native.width == 126)
    Handler.drain()
    check(native.width == 108)
    prefs.width = null
    prefs.emit(WIDTH)
    Handler.drain()
    check(native.width == -2)
    prefs.width = 42
    prefs.emit(WIDTH)
    Handler.drain()
    check(native.width == 126)
    prefs.enabled = false
    prefs.emit(MASTER)
    Handler.drain()
    check(native.width == -2)
    prefs.enabled = true
    prefs.emit(MASTER)
    Handler.drain()
    native.width = 93
    rule.apply(meter)
    check(native.width == 126)
    prefs.width = 10
    prefs.emit(null)
    Handler.drain()
    check(native.width == 93)
    val hidden = View().apply {
        isAttachedToWindow = true
        parent = ViewGroup()
        layoutParams = IconParams(81)
        tag = "slot_text_icon"
    }
    prefs.width = 42
    prefs.emit(WIDTH)
    Handler.drain()
    rule.apply(hidden)
    check(hidden.layoutParams!!.width == 81)
    // A replacement with the same numerical width is not ours.
    val other = View().apply { parent = ViewGroup(); isAttachedToWindow = true; layoutParams = IconParams(-2) }
    rule.apply(other)
    other.layoutParams = IconParams(137)
    val changed = View().apply { parent = ViewGroup(); isAttachedToWindow = true; layoutParams = IconParams(-2) }
    rule.apply(changed)
    changed.layoutParams!!.width = 99
    prefs.emit(WIDTH)
    Looper.current = null
    rule.close()
    Looper.current = Looper.main
    check(prefs.callbacks.isEmpty() && Handler.queue.size == 1)
    Handler.drain()
    check(native.width == 93 && other.layoutParams!!.width == 137 && changed.layoutParams!!.width == 99)
    rule.apply(meter)
    check(native.width == 93)
    println("PASS OS4 network width: addView, density, no loop, coalesced live width, defaults, master, ownership and cleanup")
}
"""
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--kotlin-home", type=Path, default=os.getenv("KOTLIN_HOME"))
    parser.add_argument("--rule", type=Path, default=RULE / "NetworkSpeedWidthOS4.kt")
    args = parser.parse_args()
    if not args.kotlin_home:
        parser.error("set KOTLIN_HOME or pass --kotlin-home")
    with tempfile.TemporaryDirectory() as path:
        tmp = Path(path)
        for name, body in FILES.items():
            (tmp / name).write_text(body, encoding="utf-8")
        subprocess.run(["java", "-cp", args.kotlin_home / "lib/*", "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                        "-kotlin-home", args.kotlin_home, "-d", tmp, args.rule, RULE / "NetworkSpeedOptions.kt",
                        RULE / "NetworkSpeedPolicy.kt", *tmp.glob("*.kt")], check=True)
        subprocess.run(["java", "-cp", os.pathsep.join((str(tmp), str(args.kotlin_home / "lib/*"))), "TestKt"],
                       check=True)


if __name__ == "__main__":
    main()
