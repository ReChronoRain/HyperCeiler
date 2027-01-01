/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */

package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen

import android.view.SurfaceControl
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.beforeHookMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
import java.lang.reflect.Modifier

// from https://github.com/Art-Chen/MIUI-Extra-YukiAPI/blob/f5a3ba5d17e0e62114fc355c3ff1a8daa9da94ff/app/src/main/java/moe/chenxy/miuiextra/hooker/entity/systemui/LinkageAnimCustomer.kt
class LinkageAnimCustomer : BaseHook() {
    private companion object {
        const val SET_DURATION = "setDuration"
    }


    var listener: Any? = null
    var animConfig: Any? = null
    var showEase: Any? = null
    fun initAnim() {
        if (listener != null) return

        listener =
            findClass($$"com.android.keyguard.clock.animation.ClockBaseAnimation$1").getDeclaredConstructor(
                SurfaceControl.Transaction::class.java, Int::class.java
            ).newInstance(SurfaceControl.Transaction(), 1 /* toLock */)
        showEase =
            findClass($$"miuix.animation.utils.EaseManager$InterpolateEaseStyle").declaredConstructors[0].newInstance(
                20,
                floatArrayOf(1.0f)
            )

        animConfig =
            findClass("miuix.animation.base.AnimConfig").declaredConstructors[0].newInstance()
        val listeners = animConfig!!.getObjectField("listeners") as HashSet<Any>
        listeners.add(listener!!)
    }

    private fun initWallpaperTiming() {
        val timing = WallpaperTimingOS4 { name -> findClass(name) }
        checkNotNull(hookMethod(timing.addListeners, object : IMethodHook {
            override fun after(param: HookParam) {
                if (param.hasThrowable || param.isSkipped || param.result !== param.thisObject) return
                try {
                    timing.apply(param.thisObject, param.args.firstOrNull())
                } catch (failure: ReflectiveOperationException) {
                    debugCallbackError("澎湃 OS 4 壁纸联动时长", failure)
                } catch (failure: IllegalArgumentException) {
                    debugCallbackError("澎湃 OS 4 壁纸联动时长", failure)
                }
            }
        }))
    }

    // 系统在普通壁纸和景深壁纸动画提交前创建新配置。只修改匹配到专用监听器的本次配置。
    internal class WallpaperTimingOS4(resolve: (String) -> Class<*>) {
        private val panel = resolve("com.android.keyguard.panel.KeyguardPanelViewController")
        private val listener = resolve(panel.name + "\$doWallpaperBlackAnim\$1")
        private val transition = resolve("miuix.animation.listener.TransitionListener")
        private val config = resolve("miuix.animation.base.AnimConfig")
        private val ease = resolve("miuix.animation.utils.EaseManager\$EaseStyle")
        private val interpolation = resolve("miuix.animation.utils.EaseManager\$InterpolateEaseStyle")
        private val create = interpolation.getDeclaredConstructor(Int::class.java, FloatArray::class.java)
        private val duration = interpolation.getDeclaredMethod(SET_DURATION, Long::class.java)
        private val setEase = config.getDeclaredMethod("setEase", ease)
        private val show = listener.getDeclaredField("\$show").apply { isAccessible = true }
        val addListeners = config.getDeclaredMethod(
            "addListeners", java.lang.reflect.Array.newInstance(transition, 0).javaClass
        )

        init {
            check(listener.superclass == transition && ease.isAssignableFrom(interpolation))
            check(show.type == Boolean::class.java && !Modifier.isStatic(show.modifiers))
            check(listener.getDeclaredField("this\$0").type == panel)
            check(listener.getDeclaredField("\$targetWallpaperBlack").type == Float::class.java)
            check(addListeners.returnType == config && !Modifier.isStatic(addListeners.modifiers))
            check(setEase.returnType == config && !Modifier.isStatic(setEase.modifiers))
            check(duration.returnType == interpolation && !Modifier.isStatic(duration.modifiers))
        }

        fun apply(receiver: Any, argument: Any?) {
            if (receiver.javaClass != config) return
            val entry = (argument as? Array<*>)?.singleOrNull() ?: return
            if (entry.javaClass != listener) return
            val ms = if (show.getBoolean(entry)) {
                PrefsBridge.getInt("system_ui_lock_screen_linkage_anim_on", 300)
            } else {
                PrefsBridge.getInt("system_ui_lock_screen_linkage_anim_off", 200)
            }
            if (ms !in 100..1600) return
            val style = create.newInstance(20, floatArrayOf(1f))
            duration.invoke(style, ms.toLong())
            setEase.invoke(receiver, style)
        }
    }

    override fun init() {
        if (isHyperOSVersion(4f) && android.os.Build.VERSION.SDK_INT >= 36) {
            initWallpaperTiming()
            return
        }
        findClass("com.android.keyguard.clock.animation.ClockBaseAnimation")
            .beforeHookMethod(
                "doAnimationToAod",
                Boolean::class.java,
                Boolean::class.java,
                Boolean::class.java
            ) { param ->
                val fromKeyguard = param.args[2] as Boolean
                if (!fromKeyguard) return@beforeHookMethod

                val toAod = param.args[0] as Boolean
                val hasNotification = param.args[1] as Boolean

                val on = PrefsBridge.getInt("system_ui_lock_screen_linkage_anim_on", 300)
                val off = PrefsBridge.getInt("system_ui_lock_screen_linkage_anim_off", 300)

                if (toAod) {
                    val mWallpaperHideEase =
                        param.thisObject.getObjectField("mWallpaperHideEase")
                    mWallpaperHideEase?.callMethod(SET_DURATION, off.toLong())
                } else {
                    initAnim()

                    showEase?.callMethod(SET_DURATION, on.toLong())
                    val stateStyle = callStaticMethod(
                        findClass("miuix.animation.Folme"),
                        "useValue",
                        arrayOf("WallpaperParam")
                    )
                    animConfig?.callMethod("setEase", showEase)
                    stateStyle?.callMethod("to", arrayOf("wallpaperBlack", 0f, animConfig))

                    param.thisObject.callMethod("doAnimationToAod", false, hasNotification)
                    param.result = null
                }
            }
    }
}
