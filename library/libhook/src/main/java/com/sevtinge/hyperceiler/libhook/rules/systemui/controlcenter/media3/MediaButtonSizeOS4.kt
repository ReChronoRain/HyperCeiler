/*
 * This file is part of HyperCeiler, licensed under AGPL-3.0-or-later.
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3

import android.graphics.Matrix
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3.MediaLayoutTargetsOS4.Sizes
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.PublicClass.miuiIslandMediaViewBinderImpl
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.PublicClass.miuiMediaViewControllerImpl
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.getStringIdByName
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * OS4 shares MediaAction objects between presentations. Change only the displayed
 * image matrix, preserving the original drawable, animation and touch target.
 */
internal class MediaButtonSizeOS4(private val notification: Boolean, private val island: Boolean) : BaseHook() {
    private companion object {
        const val MEDIA = "com.android.systemui.media.controls."
        const val UTILS = "com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaActionButtonUtils"
    }
    private val standardLabels = listOf(
        "controls_media_button_play", "controls_media_button_pause",
        "controls_media_button_prev", "controls_media_button_next"
    )

    private fun sizes(prefix: String, enabled: Boolean): Sizes? {
        if (!enabled) return null
        return Sizes(
            PrefsBridge.getInt(prefix + "_media_button", MediaLayoutTargetsOS4.DEFAULT),
            PrefsBridge.getInt(prefix + "_media_button_custom", MediaLayoutTargetsOS4.DEFAULT)
        ).takeIf { it.changed }
    }

    override fun init() {
        val nc = sizes("system_ui_control_center_media_control", notification)
        val di = sizes("system_ui_island_media_control", island)
        if (nc == null && di == null) return
        val action = findClassIfExists(MEDIA + "shared.model.MediaAction") ?: return
        val animation = findClassIfExists(MEDIA + "ui.animation.AnimationBindHandler")
        val session = Session()
        registerHotReloadCleanup { session.clear() }

        fun bind(owner: Class<*>?, name: String, animated: Boolean, select: (Any) -> Sizes?) {
            if (owner == null || (animated && animation == null)) return
            val method = MediaLayoutTargetsOS4.buttonBinder(
                owner, name, ImageButton::class.java, action, if (animated) animation else null
            ) ?: return
            hookMethod(method, object : IMethodHook {
                override fun after(param: HookParam) {
                    if (param.hasThrowable || param.isSkipped || !session.active.get()) return
                    if (Looper.myLooper() !== Looper.getMainLooper()) return
                    val button = param.args.firstOrNull() as? ImageButton ?: return
                    val receiver = param.thisObject
                    try {
                        val sizes = select(receiver) ?: return
                        val main = if (name == "bindButtonsCommon") {
                            // SystemUI resolves prevOrCustom/nextOrCustom using localized labels.
                            button === receiver.getObjectFieldOrNull("play") ||
                                button === receiver.getObjectFieldOrNull("prev") ||
                                button === receiver.getObjectFieldOrNull("next")
                        } else {
                            val description = button.contentDescription?.toString()
                            standardLabels.any {
                                val id = button.context.getStringIdByName(it)
                                id != 0 && button.context.getString(id) == description
                            }
                        }
                        session.bind(button, sizes.size(main))
                    } catch (error: RuntimeException) {
                        debugCallbackError("OS4 media action binding", error)
                    }
                }
            })
        }

        if (nc != null) bind(miuiMediaViewControllerImpl, "bindButtonCommon", false) { nc }
        if (di != null) bind(miuiIslandMediaViewBinderImpl, "bindButtonCommon", true) { di }
        bind(findClassIfExists(UTILS), "bindButtonsCommon", true) { utils ->
            when (utils.getObjectFieldOrNull("island")) {
                true -> di
                false -> nc
                else -> null
            }
        }
    }

    private class Session {
        val active = AtomicBoolean(true)
        private val changes = WeakHashMap<ImageButton, SizeChange>()

        fun bind(button: ImageButton, size: Int) {
            changes.remove(button)?.restore(button)
            if (button.drawable == null || size == MediaLayoutTargetsOS4.DEFAULT) return
            val change = SizeChange(button.scaleType, Matrix(button.imageMatrix), size)
            changes[button] = change
            button.addOnLayoutChangeListener(change)
            change.applyTo(button)
        }

        fun clear() {
            active.set(false)
            val cleanup = Runnable {
                changes.forEach { (button, change) -> change.restore(button) }
                changes.clear()
            }
            if (Looper.myLooper() === Looper.getMainLooper()) cleanup.run()
            else Handler(Looper.getMainLooper()).post(cleanup)
        }
    }

    private class SizeChange(
        private val original: ImageView.ScaleType, private val originalMatrix: Matrix,
        private val size: Int
    ) : View.OnLayoutChangeListener {
        private var applied: Matrix? = null

        override fun onLayoutChange(
            v: View, left: Int, top: Int, right: Int, bottom: Int,
            oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int
        ) {
            applyTo(v as ImageButton)
        }

        fun applyTo(button: ImageButton) {
            val drawable = button.drawable ?: return
            val width = button.width - button.paddingLeft - button.paddingRight
            val height = button.height - button.paddingTop - button.paddingBottom
            if (width <= 0 || height <= 0 || drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0) return
            val from = RectF(0f, 0f, drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())
            val x = (width - size) / 2f
            val y = (height - size) / 2f
            val matrix = Matrix()
            matrix.setRectToRect(from, RectF(x, y, x + size, y + size), Matrix.ScaleToFit.CENTER)
            button.scaleType = ImageView.ScaleType.MATRIX
            button.imageMatrix = matrix
            applied = matrix
        }

        fun restore(button: ImageButton) {
            button.removeOnLayoutChangeListener(this)
            if (button.scaleType != ImageView.ScaleType.MATRIX || button.imageMatrix != applied) return
            button.imageMatrix = originalMatrix
            button.scaleType = original
        }
    }
}
