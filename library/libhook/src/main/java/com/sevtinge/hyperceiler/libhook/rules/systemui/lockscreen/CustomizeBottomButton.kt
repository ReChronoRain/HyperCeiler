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

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.R
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.FlashlightController
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.Keyguard.keyguardBottomAreaInjector
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.Keyguard.leftButtonType
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MiuiStub
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.afterHookMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getAdditionalInstanceFieldAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.hookAllConstructors
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setAdditionalInstanceField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.replaceHookMethod as replaceMethod

object CustomizeBottomButton : BaseHook() {
    private const val HOT_RELOAD_LEFT_BUTTON_KEY = "CustomizeBottomButton.leftButton"

    override fun init() {
        when (leftButtonType) {
            // 隐藏左侧按钮
            1 -> hideLeftButton()
            // 左侧按钮 -> 手电筒按钮
            2 -> replaceFlashlightButton()
        }
    }

    fun hideLeftButton() {
        keyguardBottomAreaInjector.findMethod { name("updateIcons") }.createAfterHook {
                val left =
                    it.thisObject.getObjectFieldOrNullAs<LinearLayout>("mLeftAffordanceViewLayout") ?: return@createAfterHook
                left.visibility = View.GONE
            }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun replaceFlashlightButton() {
        lateinit var flashlightController: FlashlightController

        var downTime = 0L
        var leftButton: ImageView? = null
        var offDrawable: Drawable? = null
        var onDrawable: Drawable? = null

        val touchListener = View.OnTouchListener { view, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downTime = SystemClock.uptimeMillis()
                    view.animate().setDuration(100).scaleX(1.21F).scaleY(1.21F)
                }

                MotionEvent.ACTION_UP -> {
                    view.animate().setDuration(100).scaleX(1F).scaleY(1F).withEndAction {
                        if (SystemClock.uptimeMillis() - downTime >= 400) {
                            flashlightController.toggleFlashlight()
                            leftButton?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        }
                    }
                }

                MotionEvent.ACTION_CANCEL -> {
                    view.animate().setDuration(150).scaleX(1F).scaleY(1F)
                }
            }

            true
        }

        val resetImageDrawable = { isEnabled: Boolean, isPost: Boolean ->
            leftButton?.run {
                val action = action@{
                    val isInnerEnabled = getAdditionalInstanceFieldAs<Boolean?>("isEnabled")
                    if (isInnerEnabled != null) {
                        if (isInnerEnabled == isEnabled) {
                            return@action
                        } else {
                            setAdditionalInstanceField("isEnabled", isEnabled)
                        }
                    }

                    setImageDrawable(if (isEnabled) onDrawable else offDrawable)
                }

                if (isPost) {
                    post(action)
                } else {
                    action()
                }
            }
        }

        fun bindLeftButton(button: ImageView) {
            leftButton = button
            button.setOnTouchListener(touchListener)
            putHotReloadRuntimeState(HOT_RELOAD_LEFT_BUTTON_KEY, button)
            registerHotReloadCleanup {
                button.setOnTouchListener(null)
            }
        }

        val flashlightListener = object : FlashlightController.FlashlightListener {
            override fun onFlashlightError() {
                XposedLog.d(TAG, lpparam.packageName, "onFlashlightError")
                resetImageDrawable(false, true)
            }

            override fun onFlashlightChanged(isEnabled: Boolean) {
                XposedLog.d(TAG, lpparam.packageName, "onFlashlightChanged($isEnabled)")
                resetImageDrawable(isEnabled, true)
            }

            override fun onFlashlightAvailabilityChanged(isEnabled: Boolean) {
                XposedLog.d(TAG, lpparam.packageName, "onFlashlightAvailabilityChanged($isEnabled)")
                if (!isEnabled) {
                    resetImageDrawable(false, true)
                }
            }
        }

        getHotReloadRuntimeState(HOT_RELOAD_LEFT_BUTTON_KEY, ImageView::class.java)?.let { button ->
            runCatching {
                flashlightController = MiuiStub.sysUIProvider.flashlightController
                bindLeftButton(button)
            }.onFailure {
                XposedLog.w(TAG, lpparam.packageName, "Failed to restore flashlight button listener", it)
            }
        }

        loadClass("com.android.systemui.statusbar.policy.KeyguardStateControllerImpl")
            .afterHookMethod(
                "notifyKeyguardState",
                Boolean::class.java, Boolean::class.java
            ) { param ->
                val showing = param.args[0] as Boolean
                val occluded = param.args[1] as Boolean
                XposedLog.d(TAG, lpparam.packageName, "notifyKeyguardState($showing, $occluded)")

                if (showing && !occluded) {
                    resetImageDrawable(flashlightController.isEnabled(), true)
                    FlashlightController.addListener(flashlightListener)
                } else {
                    FlashlightController.removeListener(flashlightListener)
                }
            }

        fun chargeImage(param: HookParam, context: Context) {
            val mBottomIconRectIsDeep = param.thisObject.getObjectFieldAs<Boolean>("mBottomIconRectIsDeep")
            val modRes = AppsTool.getModuleRes(context)
            val theme = context.theme
            if (!mBottomIconRectIsDeep) {
                offDrawable = modRes.getDrawable(R.drawable.ic_flashlight_off_filled_black, theme)
                onDrawable = modRes.getDrawable(R.drawable.ic_flashlight_on_filled_black, theme)
            } else {
                offDrawable = modRes.getDrawable(R.drawable.ic_flashlight_off_filled, theme)
                onDrawable = modRes.getDrawable(R.drawable.ic_flashlight_on_filled, theme)
            }
        }

        keyguardBottomAreaInjector.apply {
            hookAllConstructors {
                after { param ->
                    flashlightController = MiuiStub.sysUIProvider.flashlightController

                    val context = MiuiStub.baseProvider.context
                    AppsTool.getModuleRes(context)
                    chargeImage(param, context)
                }
            }

            afterHookMethod("updateLeftIcon") { param ->
                param.thisObject.getObjectFieldAs<ImageView?>("mLeftButton")?.also {
                        resetImageDrawable(false, false)
                        bindLeftButton(it)
                    }
                val context = MiuiStub.baseProvider.context
                chargeImage(param, context)
            }
        }

        loadClass("com.android.keyguard.negative.KeyguardMoveLeftController")
            .replaceMethod("isLeftViewLaunchActivity") {
                false
            }

    }
}
