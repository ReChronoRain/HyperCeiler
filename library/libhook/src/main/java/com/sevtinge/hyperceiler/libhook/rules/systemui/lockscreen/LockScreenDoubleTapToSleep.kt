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
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.MotionEvent
import android.view.View
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getAdditionalInstanceField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setAdditionalInstanceField
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import kotlin.math.abs

object LockScreenDoubleTapToSleep : BaseHook() {
    private const val HOT_RELOAD_VIEW_KEY = "LockScreenDoubleTapToSleep.view"

    private val className by lazy {
        loadClass("com.android.systemui.shade.NotificationsQuickSettingsContainer")
    }

    override fun init() {
        if (Build.VERSION.SDK_INT == 37 && isHyperOSVersion(4f) && !isPad()) {
            val installed = runCatching { bindPhonePanel() }
                .onFailure { debugCallbackError("锁屏双击熄屏", it) }
            if (installed.getOrDefault(false)) return
        }

        getHotReloadRuntimeState(HOT_RELOAD_VIEW_KEY, View::class.java)?.let(::installTouchListener)

        className.findMethod { name("onFinishInflate") }.createHook {
                before {
                    val view = it.thisObject as View
                    installTouchListener(view)
                }
            }
    }

    // 手机锁屏面板也读取备用熄屏选项。不要改共享的布尔值，画报和时钟还会读取它。
    private fun bindPhonePanel(): Boolean {
        val configs = findClass("com.miui.utils.configs.MiuiConfigs")
        if (configs.getDeclaredField("IS_PAD").apply { isAccessible = true }.getBoolean(null)) return false
        val panel = findClass("com.android.keyguard.injector.KeyguardPanelViewInjector")
        val touch = panel.getDeclaredMethod(
            "onTouchEvent", MotionEvent::class.java, Int::class.java, Float::class.java,
            Float::class.java, Boolean::class.java, Boolean::class.java, Boolean::class.java
        )
        val option = findClass("com.miui.keyguard.KeyguardCommonSettingObserver")
            .getDeclaredMethod("isDoubleTapToSleepForPad")
        if (touch.returnType != Boolean::class.java || option.returnType != Int::class.java) return false
        val controller = panel.getDeclaredMethod("getKeyguardPanelViewController").apply { isAccessible = true }
        val root = panel.getDeclaredField("keyguardRootView").apply { isAccessible = true }
        val showing = controller.returnType.getDeclaredField("keyguardShowing").apply { isAccessible = true }
        val bouncer = controller.returnType.getDeclaredField("keyguardBouncerShowing").apply { isAccessible = true }

        // 仅主线程处理普通锁屏亮屏触摸期间生效，离开调用立即恢复，保留系统自身的区域和手势判定。
        val main = Looper.getMainLooper().thread
        var activePanel: Any? = null
        fun allowDoubleTap(current: Any): Boolean = runCatching {
            val state = controller.invoke(current)
            showing.getBoolean(state) && !bouncer.getBoolean(state) &&
                (root.get(current) as? View)?.display?.state == Display.STATE_ON
        }.getOrDefault(false)

        val handle = checkNotNull(chain(option) { call ->
            val original = call.proceed()
            val current = if (Thread.currentThread() === main) activePanel else null
            val disabled = original == -1 || original == 0
            if (current != null && disabled && allowDoubleTap(current)) 1 else original
        })
        // 第二个监听器注册失败时撤销已注册的选项监听，保留原异常供上层回退。
        var installed = false
        try {
            checkNotNull(chain(touch) { call ->
                if (Thread.currentThread() === main) {
                    val previous = activePanel
                    activePanel = call.thisObject
                    try {
                        call.proceed()
                    } finally {
                        activePanel = previous
                    }
                } else {
                    call.proceed()
                }
            })
            installed = true
        } finally {
            if (!installed) handle.unhook()
        }
        return true
    }

    private fun installTouchListener(view: View) {
        view.setAdditionalInstanceField("currentTouchTime", 0L)
        view.setAdditionalInstanceField("currentTouchX", 0f)
        view.setAdditionalInstanceField("currentTouchY", 0f)
        view.setOnTouchListener(View.OnTouchListener { v, event ->
            if (event.action != MotionEvent.ACTION_DOWN) return@OnTouchListener false

            var currentTouchTime =
                v.getAdditionalInstanceField("currentTouchTime") as? Long ?: 0L
            var currentTouchX =
                v.getAdditionalInstanceField("currentTouchX") as? Float ?: 0f
            var currentTouchY =
                v.getAdditionalInstanceField("currentTouchY") as? Float ?: 0f
            val lastTouchTime = currentTouchTime
            val lastTouchX = currentTouchX
            val lastTouchY = currentTouchY

            currentTouchTime = System.currentTimeMillis()
            currentTouchX = event.x
            currentTouchY = event.y

            if (currentTouchTime - lastTouchTime < 250L
                && abs(currentTouchX - lastTouchX) < 100f
                && abs(currentTouchY - lastTouchY) < 100f
            ) {
                val keyguardMgr =
                    v.context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager

                if (keyguardMgr.isKeyguardLocked) {
                    callMethod(
                        v.context.getSystemService(Context.POWER_SERVICE),
                        "goToSleep",
                        SystemClock.uptimeMillis()
                    )
                }
                currentTouchTime = 0L
                currentTouchX = 0f
                currentTouchY = 0f
            }

            setAdditionalInstanceField("currentTouchTime", currentTouchTime)
            setAdditionalInstanceField("currentTouchX", currentTouchX)
            setAdditionalInstanceField("currentTouchY", currentTouchY)
            v.performClick()
            false
        })
        putHotReloadRuntimeState(HOT_RELOAD_VIEW_KEY, view)
        registerHotReloadCleanup {
            view.setOnTouchListener(null)
        }
    }

}
