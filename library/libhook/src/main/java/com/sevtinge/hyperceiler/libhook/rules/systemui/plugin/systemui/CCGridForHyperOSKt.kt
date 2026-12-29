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
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui

import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.afterHookMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.beforeHookMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.replaceHookMethod as replaceMethod
import java.lang.reflect.Field

// from YunZiA
object CCGridForHyperOSKt {
    private val radius by lazy {
        PrefsBridge.getInt("system_ui_control_center_rounded_rect_radius", 72).toFloat()
    }

    private fun applyCornerRadius(drawable: Drawable?, cornerRadius: Float): Drawable? {
        if (drawable == null) return null
        var current: Drawable? = drawable
        var depth = 0
        while (current is DrawableWrapper && depth < 4) {
            current = current.drawable
            depth++
        }
        if (current is GradientDrawable) {
            val target = current.mutate() as? GradientDrawable ?: current
            target.cornerRadius = cornerRadius
            if (depth == 0) return target
        }
        return drawable
    }

    fun initCCGridForHyperOS(classLoader: ClassLoader?) {
        val loader = classLoader ?: return
        val targetRadius = radius
        val iconViewClass = loadClass("miui.systemui.controlcenter.qs.tileview.QSTileItemIconView", loader)
        // 混合背景会绕过下面的圆角设置，普通磁贴改用插件自带的形状背景。
        QSTileShape.install(iconViewClass)
        val stateClass = runCatching {
            loadClass("com.android.systemui.plugins.qs.QSTile\$State", loader)
        }.getOrNull()
        val cornerRadiusField: Field? = runCatching {
            iconViewClass.getDeclaredField("_cornerRadius").apply { isAccessible = true }
        }.getOrNull()

        iconViewClass.beforeHookMethod("setDisabledBg", Drawable::class.java) { param ->
            runCatching {
                val drawable = param.args[0] as? Drawable ?: return@beforeHookMethod
                param.args[0] = applyCornerRadius(drawable, targetRadius)
            }.onFailure {
                XposedLog.e("initCCGridForHyperOS", "radius 1 crash, $it")
            }
        }

        iconViewClass.beforeHookMethod("setEnabledBg", Drawable::class.java) { param ->
            runCatching {
                val drawable = param.args[0] as? Drawable ?: return@beforeHookMethod
                param.args[0] = applyCornerRadius(drawable, targetRadius)
            }.onFailure {
                XposedLog.e("initCCGridForHyperOS", "radius 2 crash, $it")
            }
        }

        // 同时兜底背景获取方法，防止热重载后短小的 private final setEnabledBg/setDisabledBg 被 ART 内联
        if (stateClass != null) {
            for (methodName in arrayOf(
                "getDisabledBackgroundDrawable",
                "getActiveBackgroundDrawable",
                "getBackgroundDrawable"
            )) {
                runCatching {
                    iconViewClass.afterHookMethod(methodName, stateClass) { param ->
                        val result = param.result as? Drawable ?: return@afterHookMethod
                        param.result = applyCornerRadius(result, targetRadius)
                    }
                }
            }
        }

        if (cornerRadiusField != null) {
            runCatching {
                iconViewClass.afterHookMethod("updateCornerRadius") { param ->
                    runCatching {
                        cornerRadiusField.setFloat(param.thisObject, targetRadius)
                    }
                }
            }
        }

        // OS2/OS3 加载磁贴时的圆角
        runCatching {
            iconViewClass.replaceMethod("getCornerRadius") {
                targetRadius
            }
        }.onFailure {
            XposedLog.e("initCCGridForHyperOS", "radius 4 crash, $it")
        }
    }
}
