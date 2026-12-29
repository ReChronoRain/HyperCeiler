/*
 * This file is part of HyperCeiler, licensed under AGPL-3.0-or-later.
 */
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen

import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityManager
import android.widget.FrameLayout
import android.widget.ImageView
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.R
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MiuiStub
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import java.lang.ref.WeakReference

/** Android 17 binds both buttons independently and reuses them after state changes. */
object LockscreenShortcutsOS4 : BaseHook() {
    private const val MIUI_HOST = "LockscreenShortcutsOS4.miuiController"

    override fun init() {
        val leftMode = PrefsBridge.getStringAsInt("system_ui_lock_screen_bottom_left_button", 0)
        val hideRight = PrefsBridge.getBoolean("system_ui_lock_screen_hide_camera")
        runCatching { installMiui(leftMode, hideRight) }
            .onFailure { debugCallbackError("MIUI lockscreen shortcuts", it) }
        // The AOSP blueprint can be present in DEX even when MIUI owns both views.
        // Resolve the two routes independently so either implementation can be absent.
        runCatching { installStock(leftMode, hideRight) }
            .onFailure { debugCallbackError("AOSP lockscreen shortcuts", it) }
    }

    private class Shortcut(val icon: ImageView, val frame: FrameLayout, previous: Shortcut?) {
        private val image = icon.drawable
        private val label = frame.contentDescription
        private val iconVisibility = icon.visibility
        private val frameVisibility = frame.visibility
        private val longClickable: Boolean = previous?.takeIf { it.icon === icon }?.longClickable ?: icon.isLongClickable
        private var applied: Drawable? = null

        fun hide() {
            icon.visibility = View.GONE
            frame.visibility = View.GONE
        }

        fun refreshTorch() {
            val enabled = MiuiStub.sysUIProvider.flashlightController.isEnabled()
            val id = if (enabled) R.drawable.ic_flashlight_on_filled else R.drawable.ic_flashlight_off_filled
            val resources = AppsTool.getModuleRes(icon.context)
            val drawable = resources.getDrawable(id, icon.context.theme)
            val title = resources.getIdentifier("ic_qs_title_flashlight", "string", resources.getResourcePackageName(id))
            icon.setImageDrawable(drawable)
            applied = drawable
            if (title != 0) frame.contentDescription = resources.getString(title)
        }

        fun bindTorch() {
            refreshTorch()
            icon.setOnLongClickListener { toggle() }
            icon.visibility = View.VISIBLE
            frame.visibility = View.VISIBLE
        }

        fun toggle(): Boolean {
            if (icon.isShown) runCatching {
                val controller = MiuiStub.sysUIProvider.flashlightController
                if (controller.isAvailable() || controller.isEnabled()) controller.toggleFlashlight()
            }
            return true
        }

        fun restore() {
            if (applied != null) {
                icon.setOnLongClickListener(null)
                icon.isLongClickable = longClickable
                if (icon.drawable === applied) {
                    icon.setImageDrawable(image)
                    frame.contentDescription = label
                }
            }
            icon.visibility = iconVisibility
            frame.visibility = frameVisibility
        }
    }

    private fun installMiui(leftMode: Int, hideRight: Boolean) {
        val controller = findClass("com.android.keyguard.shortcut.MiuiShortcutController")
        val visibility = controller.getDeclaredMethod("updateShortcutContentViewVisible")
        var left: Shortcut? = null
        var right: Shortcut? = null
        var active = true
        var host = getHotReloadRuntimeState(MIUI_HOST, WeakReference::class.java)
        val loaders = mutableSetOf<ClassLoader>()
        val ready = mutableSetOf<ClassLoader>()

        fun currentPlugin() = host?.get()?.getObjectFieldOrNull("miuiShortcutPlugin")

        fun release() {
            left?.restore()
            right?.restore()
            left = null
            right = null
        }

        fun update(layout: Any, changed: ImageView? = null) {
            if (!active) return
            fun read(side: String): Shortcut? {
                val image = layout.getObjectFieldOrNull("shortcutView" + side) as? ImageView ?: return null
                if (changed != null && image !== changed) return null
                val parent = layout.getObjectFieldOrNull("shortcutView" + side + "Layout") as? FrameLayout ?: return null
                if (image.parent !== parent) return null
                return Shortcut(image, parent, if (side == "Left") left else right)
            }
            if (hideRight) read("Right")?.let {
                if (right?.icon !== it.icon) right?.restore()
                if (changed != null || right?.icon !== it.icon) right = it
                it.hide()
            }
            if (leftMode !in 1..2) return
            val current = read("Left") ?: return
            if (changed == null && left?.icon === current.icon) return
            if (left?.icon !== current.icon) left?.restore()
            if (leftMode == 1) current.hide() else current.bindTorch()
            left = current
        }

        fun connect(plugin: Any) {
            if (!active || plugin.javaClass.name != "com.miui.keyguard.shortcuts.ShortcutPluginImpl") return
            val loader = plugin.javaClass.classLoader ?: return
            if (loaders.add(loader)) {
                val prefix = "com.miui.keyguard.shortcuts."
                val layout = loader.loadClass(prefix + "controller.ShortcutViewLayoutController")
                val data = loader.loadClass(prefix + "data.ShortcutEntity")
                val updateView = layout.getDeclaredMethod("updateShortcutView", data, ImageView::class.java, View::class.java)
                if (leftMode == 2) {
                    // AOD tests the swipe target separately from the ImageView's click listener.
                    // Exclude only the replaced left icon from the original launch gesture.
                    loader.loadClass(prefix + "controller.ShortcutMoveController").getDeclaredMethod(
                        "isTouchOnIcon", View::class.java, Float::class.java, Float::class.java
                    ).createBeforeHook {
                        val button = left?.icon ?: return@createBeforeHook
                        if (active && it.args[0] === button) it.result = false
                    }
                    layout.getDeclaredMethod("handleOnIconClick", Boolean::class.java).createBeforeHook {
                        val button = left ?: return@createBeforeHook
                        if (!active || it.args[0] != true ||
                            it.thisObject.getObjectFieldOrNull("shortcutViewLeft") !== button.icon) return@createBeforeHook
                        it.result = null
                        if (button.icon.context.getSystemService(AccessibilityManager::class.java)
                                ?.isTouchExplorationEnabled == true) button.toggle()
                    }
                }
                updateView.createAfterHook {
                    if (active && loader in ready && !it.hasThrowable && !it.isSkipped) runCatching {
                        if (currentPlugin()?.getObjectFieldOrNull("shortcutViewLayoutController") !== it.thisObject) {
                            return@runCatching
                        }
                        update(it.thisObject, it.args[1] as? ImageView)
                    }.onFailure { error -> debugCallbackError("MIUI shortcut data", error) }
                }
                plugin.javaClass.getDeclaredMethod("inflateShortcutViews").createAfterHook {
                    if (active && loader in ready && !it.hasThrowable && !it.isSkipped) runCatching {
                        if (currentPlugin() !== it.thisObject) return@runCatching
                        it.thisObject.getObjectFieldOrNull("shortcutViewLayoutController")?.let { layout -> update(layout) }
                    }.onFailure { error -> debugCallbackError("MIUI shortcut inflation", error) }
                }
                ready.add(loader)
            }
            if (loader !in ready) return
            plugin.getObjectFieldOrNull("shortcutViewLayoutController")?.let { update(it) }
        }

        visibility.createAfterHook {
            if (!active || it.hasThrowable || it.isSkipped) return@createAfterHook
            if (host?.get() !== it.thisObject) {
                host = WeakReference(it.thisObject)
                putHotReloadRuntimeState(MIUI_HOST, host)
            }
            runCatching { currentPlugin()?.let(::connect) }
                .onFailure { error -> debugCallbackError("MIUI shortcut plugin", error) }
        }
        controller.getDeclaredMethod("onPluginUnloaded", findClass("com.android.systemui.plugins.Plugin"),
            findClass("com.android.systemui.plugins.PluginLifecycleManager")).createAfterHook {
            if (active && host?.get() === it.thisObject) {
                host = null
                putHotReloadRuntimeState(MIUI_HOST, null)
                release()
            }
        }
        registerHotReloadCleanup {
            active = false
            if (Looper.myLooper() === Looper.getMainLooper()) release()
            else Handler(Looper.getMainLooper()).post { release() }
        }
        // A live SystemUI controller does not replay the visibility callback on hot reload.
        // Queue behind the previous generation's view cleanup, then read the current plugin.
        if (host != null) Handler(Looper.getMainLooper()).post {
            if (active) runCatching { currentPlugin()?.let(::connect) }
                .onFailure { error -> debugCallbackError("MIUI shortcut reload", error) }
        }
        if (leftMode == 2) {
            findClass("com.android.systemui.controlcenter.policy.MiuiFlashlightControllerImpl")
                .getDeclaredMethod("dispatchListeners", Int::class.java, Boolean::class.java).createAfterHook {
                    val button = left ?: return@createAfterHook
                    button.icon.post { if (active && left === button) runCatching { button.refreshTorch() } }
                }
        }
    }

    private fun installStock(leftMode: Int, hideRight: Boolean) {
        val section = findClass("com.android.systemui.keyguard.ui.view.layout.sections.DefaultShortcutsSection")
        val image = findClass("com.android.systemui.animation.view.LaunchableImageView")
        val bind = section.getDeclaredMethod("bindData", findClass("androidx.constraintlayout.widget.ConstraintLayout"))
        val leftHandle = section.getDeclaredField("leftShortcutHandle").apply { isAccessible = true }
        val rightHandle = section.getDeclaredField("rightShortcutHandle").apply { isAccessible = true }
        fun readButton(handle: Any?): ImageView? {
            if (handle == null) return null
            val view = handle.javaClass.getDeclaredField("\$view").apply { isAccessible = true }.get(handle)
            return (view as? ImageView)?.takeIf { image.isInstance(it) }
        }
        var left = WeakReference<ImageView>(null)
        var right = WeakReference<ImageView>(null)
        var active = true
        if (leftMode == 1 || hideRight) {
            image.getDeclaredMethod("setVisibility", Int::class.javaPrimitiveType).createBeforeHook {
                if (active && ((leftMode == 1 && it.thisObject === left.get()) ||
                        (hideRight && it.thisObject === right.get()))) it.args[0] = View.GONE
            }
        }
        var updateFlashlight: ((ImageView) -> Unit)? = null
        if (leftMode == 2) {
            // Optional. A renamed flashlight controller must not break the right shortcut.
            runCatching {
                val dispatch = findClass("com.android.systemui.controlcenter.policy.MiuiFlashlightControllerImpl")
                    .getDeclaredMethod("dispatchListeners", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                val iconBind = findClass("com.android.systemui.common.ui.binder.IconViewBinder")
                    .getDeclaredMethod("bind", findClass("com.android.systemui.common.shared.model.Icon"),
                        ImageView::class.java)
                var pressed = false
                val touch = View.OnTouchListener { v, event ->
                    if (!active || v !== left.get()) return@OnTouchListener false
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> pressed = true
                        MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> pressed = false
                        MotionEvent.ACTION_MOVE -> if (event.x < 0 || event.y < 0 ||
                            event.x >= v.width || event.y >= v.height) pressed = false
                        MotionEvent.ACTION_UP -> {
                            if (pressed && event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout()) {
                                runCatching {
                                    val torch = MiuiStub.sysUIProvider.flashlightController
                                    if (torch.isAvailable() || torch.isEnabled()) {
                                        torch.toggleFlashlight()
                                        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                    }
                                }
                            }
                            pressed = false
                        }
                    }
                    true
                }
                fun refresh(button: ImageView) {
                    if (!active || button !== left.get()) return
                    runCatching {
                        val torch = MiuiStub.sysUIProvider.flashlightController
                        val icon = if (torch.isEnabled()) R.drawable.ic_flashlight_on_filled
                            else R.drawable.ic_flashlight_off_filled
                        val drawable = AppsTool.getModuleRes(button.context).getDrawable(icon, button.context.theme)
                        button.setImageDrawable(drawable)
                        button.setOnTouchListener(touch)
                    }
                }
                iconBind.createAfterHook { param ->
                    val button = left.get() ?: return@createAfterHook
                    if (param.args[1] === button) button.post { refresh(button) }
                }
                dispatch.createAfterHook {
                    left.get()?.let { button -> button.post { refresh(button) } }
                }
                updateFlashlight = ::refresh
            }
        }
        bind.createAfterHook { param ->
            if (!active) return@createAfterHook
            val owner = param.thisObject
            if (hideRight) runCatching {
                val button = readButton(rightHandle.get(owner))
                right = WeakReference(button)
                button?.visibility = View.GONE
            }
            if (leftMode in 1..2) runCatching {
                val button = readButton(leftHandle.get(owner))
                left = WeakReference(button)
                if (button != null) {
                    if (leftMode == 1) button.visibility = View.GONE
                    else button.post { updateFlashlight?.invoke(button) }
                }
            }
        }
        registerHotReloadCleanup {
            active = false
            if (updateFlashlight != null) left.get()?.let { button -> button.post { button.setOnTouchListener(null) } }
            left.clear()
            right.clear()
        }
    }
}
