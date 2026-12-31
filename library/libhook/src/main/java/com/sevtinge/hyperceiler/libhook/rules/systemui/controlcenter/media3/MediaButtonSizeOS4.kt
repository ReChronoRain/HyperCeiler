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
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.PublicClass.miuiMediaViewControllerImpl
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.getStringIdByName
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** OS4 的多个媒体界面共享动作。只缩放通知面板的图像，保留原图、动画和触摸范围。 */
internal class MediaButtonSizeOS4(main: Int, custom: Int) : BaseHook() {
    private companion object {
        const val DEFAULT = 140
        const val MEDIA = "com.android.systemui.media.controls."
        const val UTILS = "com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaActionButtonUtils"
        val standardLabels = listOf(
            "controls_media_button_play", "controls_media_button_pause",
            "controls_media_button_prev", "controls_media_button_next"
        )
    }

    private val mainSize = if (main in 50..200) main else DEFAULT
    private val customSize = if (custom in 50..200) custom else DEFAULT

    override fun init() {
        if (mainSize == DEFAULT && customSize == DEFAULT) return
        val action = findClassIfExists(MEDIA + "shared.model.MediaAction") ?: return
        val session = Session()
        registerHotReloadCleanup { session.clear() }
        bind(session, miuiMediaViewControllerImpl, action)
        val animation = findClassIfExists(MEDIA + "ui.animation.AnimationBindHandler") ?: return
        bind(session, findClassIfExists(UTILS), action, animation)
    }

    private fun bind(session: Session, owner: Class<*>?, action: Class<*>, animation: Class<*>? = null) {
        if (owner == null) return
        val shared = animation != null
        val name = if (shared) "bindButtonsCommon" else "bindButtonCommon"
        val types = if (animation == null) arrayOf(ImageButton::class.java, action)
            else arrayOf(ImageButton::class.java, action, animation)
        // 部分版本的方法名带数字后缀。参数或返回类型不匹配、候选不唯一时保留系统行为。
        val method = owner.declaredMethods.singleOrNull {
            it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) &&
                it.parameterTypes.contentEquals(types) && matches(it.name, name)
        } ?: return
        hookMethod(method, object : IMethodHook {
            override fun after(param: HookParam) {
                if (param.hasThrowable || param.isSkipped || !session.active.get()) return
                if (Looper.myLooper() !== Looper.getMainLooper()) return
                val button = param.args.firstOrNull() as? ImageButton ?: return
                val receiver = param.thisObject
                runCatching {
                    // 共享绑定器也处理超级岛。必须能确认当前按钮属于通知面板。
                    if (shared && receiver.getObjectFieldOrNull("island") != false) return
                    val main = if (shared) {
                        button === receiver.getObjectFieldOrNull("play") ||
                            button === receiver.getObjectFieldOrNull("prev") ||
                            button === receiver.getObjectFieldOrNull("next")
                    } else {
                        isStandard(button)
                    }
                    session.bind(button, if (main) mainSize else customSize)
                }.onFailure { error ->
                    // 保留运行时异常兜底，其他错误仍交给宿主处理。
                    if (error !is RuntimeException) throw error
                    debugCallbackError("通知面板媒体动作绑定", error)
                }
            }
        })
    }

    private fun matches(actual: String, name: String): Boolean {
        if (actual == name) return true
        val prefix = name + '$'
        return actual.startsWith(prefix) && actual.removePrefix(prefix).toIntOrNull() != null
    }

    private fun isStandard(button: ImageButton): Boolean {
        val description = button.contentDescription?.toString() ?: return false
        return standardLabels.any {
            val id = button.context.getStringIdByName(it)
            id != 0 && button.context.getString(id) == description
        }
    }

    private class Session {
        val active = AtomicBoolean(true)
        private val changes = WeakHashMap<ImageButton, SizeChange>()

        fun bind(button: ImageButton, size: Int) {
            // 按钮复用时先撤销上一次尺寸，避免叠加监听器。
            changes.remove(button)?.restore(button)
            if (button.drawable == null || size == DEFAULT) return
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
            if (width <= 0 || height <= 0) return
            val sourceWidth = drawable.intrinsicWidth
            val sourceHeight = drawable.intrinsicHeight
            if (sourceWidth <= 0 || sourceHeight <= 0) return
            val from = RectF(0f, 0f, sourceWidth.toFloat(), sourceHeight.toFloat())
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
            // 系统已重新设置矩阵时，不能用旧值覆盖。
            if (button.scaleType != ImageView.ScaleType.MATRIX || button.imageMatrix != applied) return
            button.imageMatrix = originalMatrix
            button.scaleType = original
        }
    }
}
