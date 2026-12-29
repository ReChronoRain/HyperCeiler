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
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.beforeHookMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
import java.lang.reflect.Modifier

// from https://github.com/Art-Chen/MIUI-Extra-YukiAPI/blob/f5a3ba5d17e0e62114fc355c3ff1a8daa9da94ff/app/src/main/java/moe/chenxy/miuiextra/hooker/entity/systemui/LinkageAnimCustomer.kt
class LinkageAnimCustomer : BaseHook() {

    override fun init() {
        if (!isMoreHyperOSVersion(4f)) {
            initLegacy()
            return
        }
        val timing = WallpaperTimingOS4 { name -> findClass(name) }
        checkNotNull(hookMethod(timing.addListeners, object : IMethodHook {
            override fun after(param: HookParam) {
                if (param.hasThrowable || param.isSkipped || param.result !== param.thisObject) return
                try {
                    timing.apply(param.thisObject, param.args.firstOrNull())
                } catch (failure: ReflectiveOperationException) {
                    debugCallbackError("OS4 wallpaper timing", failure)
                } catch (failure: RuntimeException) {
                    debugCallbackError("OS4 wallpaper timing", failure)
                }
            }
        }))
    }

    /**
     * OS4 moved the wallpaper animation out of ClockBaseAnimation. Both the normal
     * and depth paths in doWallpaperBlackAnim create a fresh AnimConfig and add
     * this listener before submitting it to Folme. Match only that listener and
     * change the new config, never the shared easing objects on the panel.
     */
    internal class WallpaperTimingOS4(resolve: (String) -> Class<*>) {
        private val panel = resolve("com.android.keyguard.panel.KeyguardPanelViewController")
        private val listener = resolve(panel.name + "\$doWallpaperBlackAnim\$1")
        private val transition = resolve("miuix.animation.listener.TransitionListener")
        private val config = resolve("miuix.animation.base.AnimConfig")
        private val ease = resolve("miuix.animation.utils.EaseManager\$EaseStyle")
        private val interpolation = resolve("miuix.animation.utils.EaseManager\$InterpolateEaseStyle")
        private val create = interpolation.getDeclaredConstructor(Int::class.java, FloatArray::class.java)
        private val duration = interpolation.getDeclaredMethod("setDuration", Long::class.java)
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

    private fun initLegacy() {
        val clock = findClassIfExists("com.android.keyguard.clock.animation.ClockBaseAnimation") ?: return
        val flag = Boolean::class.java
        val method = clock.declaredMethods.singleOrNull {
            it.name == "doAnimationToAod" && it.parameterTypes.contentEquals(arrayOf(flag, flag, flag))
        } ?: return
        val legacy = lazy {
            val listener = findClass(clock.name + "\$1")
                .getDeclaredConstructor(SurfaceControl.Transaction::class.java, Int::class.java)
                .newInstance(SurfaceControl.Transaction(), 1)
            val ease = findClass("miuix.animation.utils.EaseManager\$InterpolateEaseStyle")
                .getDeclaredConstructor(Int::class.java, FloatArray::class.java)
                .newInstance(20, floatArrayOf(1f))
            val config = findClass("miuix.animation.base.AnimConfig").getDeclaredConstructor().newInstance()
            @Suppress("UNCHECKED_CAST")
            val listeners = config.getObjectFieldOrNull("listeners") as MutableSet<Any>
            listeners.add(listener)
            ease to config
        }
        clock.beforeHookMethod(method.name, *method.parameterTypes) { param ->
            if (param.args[2] != true) return@beforeHookMethod
            if (param.args[0] == true) {
                val off = PrefsBridge.getInt("system_ui_lock_screen_linkage_anim_off", 300)
                param.thisObject.getObjectFieldOrNull("mWallpaperHideEase")?.callMethod("setDuration", off.toLong())
            } else {
                val (ease, config) = runCatching { legacy.value }.getOrNull() ?: return@beforeHookMethod
                val on = PrefsBridge.getInt("system_ui_lock_screen_linkage_anim_on", 300)
                ease.callMethod("setDuration", on.toLong())
                config.callMethod("setEase", ease)
                val state = callStaticMethod(findClass("miuix.animation.Folme"), "useValue", arrayOf("WallpaperParam"))
                    ?: return@beforeHookMethod
                state.callMethod("to", arrayOf("wallpaperBlack", 0f, config))
                param.thisObject.callMethod("doAnimationToAod", false, param.args[1])
                param.result = null
            }
        }
    }
}
