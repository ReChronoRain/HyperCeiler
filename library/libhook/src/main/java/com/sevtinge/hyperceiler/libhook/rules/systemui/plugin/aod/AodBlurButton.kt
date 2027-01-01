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
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.aod

import android.view.View
import android.widget.ImageView
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.BlurButton
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.ShortcutEntity
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setBooleanField

object AodBlurButton {
    private val hyperBlur by lazy {
        PrefsBridge.getBoolean("system_ui_lock_screen_hyper_blur_button")
    }
    private val useCustomContrast by lazy {
        BlurButton.isTransparencyLow(
            PrefsBridge.getInt("system_ui_lock_screen_blur_button_bg_color", 0)
        )
    }

    fun initLoader(classLoader: ClassLoader) {
        val aodPlugin = loadClass(
            "com.miui.keyguard.shortcuts.controller.ShortcutViewLayoutController",
            classLoader
        )
        val perSide = isHyperOSVersion(4f)
        aodPlugin.findMethod { name("updateShortcutView") }
            .createAfterHook {
                val controller = it.thisObject
                if (perSide && it.args.size == 3) {
                    val icon = it.args[1] as? ImageView
                    if (icon != null && it.args[2] is View && ownsIcon(controller, icon)) {
                        updateContrast(controller)
                        updateIcon(icon)
                    }
                } else {
                    updateContrast(controller)
                    updatePair(controller, it.args.firstOrNull())
                }
            }
    }

    private fun ownsIcon(controller: Any, icon: ImageView): Boolean =
        icon === controller.getObjectFieldOrNullAs<ImageView>("shortcutViewLeft") ||
            icon === controller.getObjectFieldOrNullAs<ImageView>("shortcutViewRight")

    private fun updateContrast(controller: Any) {
        if (useCustomContrast) {
            val color = PrefsBridge.getInt("system_ui_lock_screen_blur_button_bg_color", 0)
            controller.setBooleanField("isBottomIconRectIsDeep", BlurButton.isColorDark(color))
        }
    }

    // 澎湃系统 4 分别绑定左右图标，另一侧此时可能还没有创建。
    private fun updateIcon(icon: ImageView) {
        if (hyperBlur) {
            if (icon.drawable != null) BlurButton.addHyBlur(icon)
        } else if (icon.drawable == null) {
            icon.background = null
        } else {
            // 普通模糊依赖窗口。首次绑定可能早于视图加入窗口，延后再核实图标状态。
            icon.post {
                if (icon.isAttachedToWindow && icon.drawable != null) {
                    BlurButton.setNewBackgroundBlur(icon, useRadius = true)?.let { icon.background = it }
                }
            }
        }
    }

    private fun updatePair(controller: Any, entity: Any?) {
        val left = controller.getObjectFieldAs<ImageView>("shortcutViewLeft")
        val right = controller.getObjectFieldAs<ImageView>("shortcutViewRight")
        if (hyperBlur) {
            BlurButton.addHyBlur(left)
            BlurButton.addHyBlur(right)
        } else if (entity != null) {
            val visible = ShortcutEntity(entity).drawable != null
            left.background = if (visible) BlurButton.setNewBackgroundBlur(left) else null
            right.background = if (visible) BlurButton.setNewBackgroundBlur(right) else null
        }
    }
}
