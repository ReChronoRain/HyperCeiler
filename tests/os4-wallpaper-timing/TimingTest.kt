/*
 * This file is part of HyperCeiler, licensed under AGPL-3.0-or-later.
 */
import com.android.keyguard.panel.KeyguardPanelViewController
import com.android.keyguard.panel.`KeyguardPanelViewController$doWallpaperBlackAnim$1` as Wallpaper
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.LinkageAnimCustomer
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import miuix.animation.base.AnimConfig
import miuix.animation.listener.TransitionListener
import miuix.animation.utils.EaseManager.InterpolateEaseStyle

private fun attach(
    config: AnimConfig, vararg listeners: TransitionListener,
    fail: Boolean = false, skipped: Boolean = false, returned: Any? = config
) {
    if (!fail && !skipped) config.addListeners(*listeners)
    val frame = HookParam(config, arrayOf(listeners), fail, skipped, returned)
    BaseHook.installed!!.after(frame)
    check(frame.result === returned && frame.isSkipped == skipped && frame.hasThrowable == fail)
}

private fun checkDuration(show: Boolean, expected: Long): InterpolateEaseStyle {
    val config = AnimConfig()
    val panel = KeyguardPanelViewController()
    val listener = Wallpaper(show, if (show) 0f else 0.8f, panel)
    val tracker = TransitionListener()
    attach(config, listener)
    val style = config.current as InterpolateEaseStyle
    attach(config, tracker)
    check(config.listeners == listOf(listener, tracker))
    check(config.current === style && style.style == 20 && style.parameters.contentEquals(floatArrayOf(1f)))
    check(style.ms == expected)
    return style
}

fun main() {
    LinkageAnimCustomer().init()
    val on = checkDuration(true, 300)
    val off = checkDuration(false, 200)
    check(on !== off)
    PrefsBridge.prefs["system_ui_lock_screen_linkage_anim_on"] = 100
    PrefsBridge.prefs["system_ui_lock_screen_linkage_anim_off"] = 1600
    checkDuration(true, 100)
    checkDuration(false, 1600)
    check(on.ms == 300L && off.ms == 200L)
    val config = AnimConfig()
    val original = config.current
    val listener = Wallpaper(true, 0f, KeyguardPanelViewController())
    attach(config, listener, fail = true)
    attach(config, listener, skipped = true)
    attach(config, listener, returned = null)
    attach(config, TransitionListener())
    attach(config, listener, TransitionListener())
    attach(config)
    for (bad in intArrayOf(-1, 99, 1601, Int.MAX_VALUE)) {
        PrefsBridge.prefs["system_ui_lock_screen_linkage_anim_on"] = bad
        attach(config, listener)
    }
    check(config.current === original)
    println("PASS: OS4 on/off durations, instance isolation, original listeners and tracker, skips and malformed values")
}
