import android.graphics.drawable.Drawable
import android.os.*
import android.view.View
import android.widget.ImageView
import com.android.keyguard.shortcut.MiuiShortcutController
import com.android.systemui.controlcenter.policy.MiuiFlashlightControllerImpl
import com.miui.keyguard.shortcuts.ShortcutPluginImpl
import com.miui.keyguard.shortcuts.controller.*
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.LockscreenShortcutsOS4
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MiuiStub
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*

private fun ShortcutViewLayoutController.bind(icon: ImageView, image: Drawable?, label: String) {
    // MIUI writes the icon, both visibilities and the frame label before the after-hook.
    icon.setImageDrawable(image)
    icon.visibility = if (image != null) View.VISIBLE else View.GONE
    icon.parent!!.visibility = icon.visibility
    icon.parent!!.contentDescription = label
    emit("updateShortcutView", null, icon, icon.parent)
}

private fun reload(leftMode: Int?, hideRight: Boolean = false) {
    Looper.main = false
    BaseHook.cleanup.reversed().forEach { it() }
    BaseHook.cleanup.clear()
    hooks.clear()
    if (leftMode != null) {
        PrefsBridge.leftMode = leftMode
        PrefsBridge.hideRight = hideRight
        LockscreenShortcutsOS4.init()
    }
    Looper.main = true
    Handler.drain()
}

fun main() {
    val layout = ShortcutViewLayoutController()
    val plugin = ShortcutPluginImpl(layout)
    val host = MiuiShortcutController(plugin)
    val move = ShortcutMoveController()
    val left = layout.shortcutViewLeft
    val right = layout.shortcutViewRight
    LockscreenShortcutsOS4.init()
    host.emit("updateShortcutContentViewVisible")
    check(left.drawable?.id == 102 && left.longClick?.invoke() == true && MiuiStub.on)
    check(!right.isShown && right.parent!!.visibility == View.GONE)
    check(move.emit("isTouchOnIcon", left) == false && move.emit("isTouchOnIcon", right) == Unit)
    check(layout.emit("handleOnIconClick", false) == Unit)
    check(layout.emit("handleOnIconClick", true) == null && MiuiStub.on)
    left.context.manager.isTouchExplorationEnabled = true
    layout.emit("handleOnIconClick", true)
    check(!MiuiStub.on)
    val camera = Drawable(8)
    layout.bind(left, Drawable(6), "old")
    layout.bind(left, camera, "camera")
    layout.bind(right, null, "unavailable")
    host.emit("updateShortcutContentViewVisible")
    check(left.drawable?.id == 102 && left.parent!!.contentDescription == "Torch")
    left.longClick!!.invoke()
    MiuiFlashlightControllerImpl().emit("dispatchListeners")
    Handler.drain()
    check(left.drawable?.id == 101)
    MiuiFlashlightControllerImpl().emit("dispatchListeners")
    reload(1)
    check(!left.isShown && left.drawable === camera && left.parent!!.contentDescription == "camera")
    check(!left.isLongClickable && left.longClick == null && !right.isShown)
    reload(2, true)
    check(left.isShown && left.isLongClickable && left.drawable?.id == 101)
    layout.bind(right, Drawable(7), "right")
    val replacement = ShortcutViewLayoutController()
    plugin.shortcutViewLayoutController = replacement
    plugin.emit("inflateShortcutViews")
    check(right.isShown && left.drawable === camera && left.longClick == null)
    check(!replacement.shortcutViewRight.isShown && replacement.shortcutViewLeft.longClick != null)
    layout.bind(left, Drawable(9), "obsolete")
    check(left.drawable?.id == 9 && left.longClick == null)
    check(move.emit("isTouchOnIcon", replacement.shortcutViewLeft) == false)
    host.miuiShortcutPlugin = null
    host.emit("onPluginUnloaded")
    plugin.emit("inflateShortcutViews")
    check(replacement.shortcutViewRight.isShown && replacement.shortcutViewLeft.longClick == null)
    check(move.emit("isTouchOnIcon", replacement.shortcutViewLeft) == Unit)
    host.miuiShortcutPlugin = plugin
    host.emit("updateShortcutContentViewVisible")
    check(replacement.shortcutViewLeft.longClick != null)
    reload(null)
    check(replacement.shortcutViewLeft.drawable == null && !replacement.shortcutViewLeft.isLongClickable)
    check(replacement.shortcutViewRight.isShown)
    println("PASS MIUI shortcuts: torch, accessibility, rebind, reload, reinflation, unload, stale callbacks")
}
