/*
  * This file is part of HyperCeiler.

  * HyperCeiler is free software: you can redistribute it and/or modify
  * it under the terms of the GNU Affero General Public License as
  * published by the Free Software Foundation, either version 3 of the
  * License.

  * This program is distributed in the hope that it will be useful,
  * but WITHOUT ANY WARRANTY; without even the implied warranty of
  * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
  * GNU Affero General Public License for more details.

  * You should have received a copy of the GNU Affero General Public License
  * along with this program.  If not, see <https://www.gnu.org/licenses/>.

  * Copyright (C) 2023-2026 HyperCeiler Contributions
*/
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.BlurUtils.createBlurDrawable
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.MiBlurUtilsKt.addMiBackgroundBlendColor
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.MiBlurUtilsKt.clearMiBackgroundBlendColor
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.MiBlurUtilsKt.setMiBackgroundBlurMode
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.MiBlurUtilsKt.setMiBackgroundBlurRadius
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.MiBlurUtilsKt.setMiViewBlurMode
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.MiBlurUtilsKt.setPassWindowBlurEnabled
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.Keyguard.keyguardBottomAreaInjector
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.Keyguard.leftButtonType
import io.github.lingqiqi5211.ezhooktool.core.findAllMethods
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHooks
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setBooleanField

object BlurButton : BaseHook() {
    private val removeRight by lazy {
        PrefsBridge.getBoolean("system_ui_lock_screen_hide_camera")
    }
    private val radius by lazy {
        PrefsBridge.getInt("system_ui_lock_screen_blur_button_radius", 40)
    }
    private val hyperBlur by lazy {
        PrefsBridge.getBoolean("system_ui_lock_screen_hyper_blur_button")
    }
    private val blurBotton by lazy {
        isTransparencyLow(PrefsBridge.getInt("system_ui_lock_screen_blur_button_bg_color", 0))
    }

    override fun init() {
        // by StarVoyager
        keyguardBottomAreaInjector.findAllMethods {
            filter { name in setOf("updateLeftIcon", "updateRightIcon") }
        }.createHooks {
                after { param ->
                    runCatching {
                        if (hyperBlur) hyperBlur(param) else systemBlur(param)
                        if (blurBotton) param.thisObject.setBooleanField(
                            "mBottomIconRectIsDeep",
                            isColorDark(PrefsBridge.getInt("system_ui_lock_screen_blur_button_bg_color", 0))
                        )
                    }
                }
            }
    }

    private fun systemBlur(param: HookParam) {
        val mLeftAffordanceView: ImageView =
            param.thisObject.getObjectFieldOrNullAs<ImageView>("mLeftButton")!!
        val mRightAffordanceView: ImageView =
            param.thisObject.getObjectFieldOrNullAs<ImageView>("mRightButton")!!
        // Your blur logic
        val context = param.thisObject.getObjectFieldAs("mContext") as Context
        val keyguardManager =
            context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager

        if (keyguardManager.isKeyguardLocked) {
            mLeftAffordanceView.background = if (leftButtonType != 1) {
                setNewBackgroundBlur(mLeftAffordanceView)
            } else null
            mRightAffordanceView.background = if (!removeRight) {
                setNewBackgroundBlur(mRightAffordanceView)
            } else null
        } else {
            mLeftAffordanceView.background = null
            mRightAffordanceView.background = null
        }

    }

    private fun hyperBlur(param: HookParam) {
        val mLeftAffordanceView: ImageView =
            param.thisObject.getObjectFieldOrNullAs<ImageView>("mLeftButton")!!
        val mRightAffordanceView: ImageView =
            param.thisObject.getObjectFieldOrNullAs<ImageView>("mRightButton")!!

        if (leftButtonType != 1) {
            addHyBlur(mLeftAffordanceView)
        }
        if (!removeRight) {
            addHyBlur(mRightAffordanceView)
        }
    }

    fun setNewBackgroundBlur(imageView: ImageView, useRadius: Boolean = false): LayerDrawable? {
        // 澎湃系统 4 的按钮尺寸由宿主确定，两种材质使用同一个半径，旧系统保留原内缩。
        val size = if (useRadius) mapValueToRange(radius) else 100
        val left = if (useRadius) (imageView.width / 2 - size).coerceAtLeast(0) else radius
        val top = if (useRadius) (imageView.height / 2 - size).coerceAtLeast(0) else radius
        val background = createBlurDrawable(
            imageView, 40, size, Color.argb(60, 255, 255, 255)
        ) ?: return null
        return LayerDrawable(arrayOf(background)).apply {
            setLayerInset(0, left, top, left, top)
        }
    }

    fun addHyBlur(view: ImageView) {
        val hyRadius = mapValueToRange(radius)

        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setOval(
                    (view.width / 2) - hyRadius,
                    (view.height / 2) - hyRadius,
                    (view.width / 2) + hyRadius,
                    (view.height / 2) + hyRadius
                )
            }
        }

        // 启用裁剪
        view.clipToOutline = true
        view.apply {
            clearMiBackgroundBlendColor()
            setPassWindowBlurEnabled(true)
            setMiViewBlurMode(1)
            setMiBackgroundBlurMode(1)
            setMiBackgroundBlurRadius(100)
            addMiBackgroundBlendColor(PrefsBridge.getInt("system_ui_lock_screen_blur_button_bg_color", 0), 101)
        }
    }

    private fun mapValueToRange(dynamicValue: Int): Int {
        return 60 + ((dynamicValue - 10) * 60 / 50)
    }

    fun isTransparencyLow(color: Int): Boolean {
        val alpha = (color shr 24) and 0xFF
        return alpha > 92
    }

    fun isColorDark(color: Int): Boolean {
        val red = (color shr 16) and 0xFF
        val green = (color shr 8) and 0xFF
        val blue = color and 0xFF

        val brightness = 0.299 * red + 0.587 * green + 0.114 * blue

        return brightness < 128
    }

}
