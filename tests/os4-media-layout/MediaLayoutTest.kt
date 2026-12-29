/*
 * This file is part of HyperCeiler, licensed under AGPL-3.0-or-later.
 */
package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3

import android.widget.ImageButton
import android.widget.ImageView
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import java.lang.reflect.Method

private class Notification {
    fun `updateLayout$1`() {}
    fun updateLayoutState() {}
    fun updateLayout(unknown: Int) {}
}

private class Island {
    fun `reInflateView$2`() {}
    fun resetPlayerHolder() {}
}

private class Fallback {
    fun `reInflateView$42`() {}
}

private class Changed {
    fun `updateLayout$9`() {}
    fun updateLayout() {}
    fun bindButtonCommon(button: ImageButton, action: String): Boolean = true
}

private class Invalid {
    companion object {
        @JvmStatic fun resetPlayerHolder() {}
    }
    fun reInflateView(unrelated: Int) {}
}

class Action
class Animation
class NC {
    fun bindButtonCommon(button: ImageButton, action: Action) {}
    fun bindButtonCommon(button: ImageButton) {}
}
class DI {
    fun bindButtonCommon(button: ImageButton, action: Action, animation: Animation) {}
}
class Shared {
    @JvmField var island = false
    @JvmField var prev: ImageButton? = null
    @JvmField var next: ImageButton? = null
    @JvmField var play: ImageButton? = null
    fun bindButtonsCommon(button: ImageButton, action: Action, animation: Animation) {}
}

private fun invoke(receiver: Any, button: ImageButton, fail: Boolean = false, skip: Boolean = false) {
    val callback = BaseHook.hooks.getValue(receiver.javaClass)
    callback.after(HookParam(receiver, arrayOf(button, Action()), fail, skip))
}

private fun ImageButton.target() = imageMatrix.size

fun main() {
    val targets = MediaLayoutTargetsOS4
    check(targets.holderUpdate(Notification::class.java, false)?.name == "updateLayout\$1")
    check(targets.holderUpdate(Island::class.java, true)?.name == "resetPlayerHolder")
    check(targets.holderUpdate(Fallback::class.java, true)?.name == "reInflateView\$42")
    check(targets.holderUpdate(Changed::class.java, false) == null)
    check(targets.holderUpdate(Invalid::class.java, true) == null)
    check(targets.buttonBinder(Changed::class.java, "bindButtonCommon",
        ImageButton::class.java, String::class.java, null) == null)
    check(!MediaLayoutTargetsOS4.Sizes(201, -1).changed)
    check(MediaLayoutTargetsOS4.Sizes(50, 200).size(true) == 50)
    check(MediaLayoutTargetsOS4.Sizes(50, 200).size(false) == 200)

    MediaButtonSizeOS4(true, true).init()
    check(BaseHook.hooks.isEmpty())
    PrefsBridge.values["system_ui_control_center_media_control_media_button"] = 130
    PrefsBridge.values["system_ui_control_center_media_control_media_button_custom"] = 120
    PrefsBridge.values["system_ui_island_media_control_media_button"] = 90
    PrefsBridge.values["system_ui_island_media_control_media_button_custom"] = 60
    val shared = Shared()
    val button = ImageButton()
    button.contentDescription = "播放"
    MediaButtonSizeOS4(false, true).init()
    check(BaseHook.hooks.keys == setOf(DI::class.java, Shared::class.java))
    invoke(shared, button)
    check(button.target() == 0)
    invoke(DI(), button, fail = true)
    invoke(DI(), button, skip = true)
    check(button.target() == 0)
    invoke(DI(), button)
    check(button.target() == 90)
    button.contentDescription = "收藏"
    invoke(DI(), button)
    check(button.target() == 60 && button.listeners.size == 1)
    BaseHook.clear()
    check(button.listeners.isEmpty() && button.scaleType == ImageView.ScaleType.FIT_CENTER)

    MediaButtonSizeOS4(true, true).init()
    check(BaseHook.hooks.size == 3)
    button.contentDescription = "下一首"
    invoke(NC(), button)
    check(button.target() == 130)
    invoke(shared, button)
    check(button.target() == 120) // A custom slot can have a standard label.
    shared.next = button
    invoke(shared, button)
    check(button.target() == 130)
    shared.island = true
    invoke(shared, button)
    check(button.target() == 90)
    shared.next = null
    invoke(shared, button)
    check(button.target() == 60)
    button.width = 360
    button.layout()
    check(button.imageMatrix.left == 150f)
    BaseHook.clear()
    check(button.target() == 0 && button.listeners.isEmpty())
    PrefsBridge.values.remove("system_ui_control_center_media_control_media_button_custom")
    MediaButtonSizeOS4(true, false).init()
    invoke(NC(), button)
    check(button.target() == 130)
    button.contentDescription = "收藏"
    invoke(NC(), button)
    check(button.target() == 0 && button.listeners.isEmpty())
    button.width = 0
    shared.island = false
    shared.play = button
    invoke(shared, button)
    check(button.target() == 0)
    button.width = 270
    button.layout()
    check(button.target() == 130 && button.imageMatrix.left == 70f)
    BaseHook.clear()
    println("PASS: OS4 layout targets, per-card preferences, all three binders, rebind, relayout and cleanup")
}
