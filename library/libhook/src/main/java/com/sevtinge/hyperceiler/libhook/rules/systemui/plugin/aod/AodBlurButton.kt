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
                val icon = if (perSide && it.args.size == 3) {
                    val target = it.args[1] as? ImageView ?: return@createAfterHook
                    // 左右按钮不一定同时创建。已命中左侧时不再反射读取右侧。
                    if (it.args[2] !is View ||
                        (target !== controller.getObjectFieldOrNullAs<ImageView>("shortcutViewLeft") &&
                            target !== controller.getObjectFieldOrNullAs<ImageView>("shortcutViewRight"))
                    ) {
                        return@createAfterHook
                    }
                    target
                } else null

                if (useCustomContrast) controller.setBooleanField(
                    "isBottomIconRectIsDeep",
                    BlurButton.isColorDark(
                        PrefsBridge.getInt("system_ui_lock_screen_blur_button_bg_color", 0)
                    )
                )

                // 澎湃系统 4 按左右侧分别更新。以本次已绑定的实际图像为准。
                if (icon != null) {
                    if (hyperBlur) {
                        // 图像为空时宿主已隐藏该侧，无需为不可见按钮设置材质。
                        if (icon.drawable != null) BlurButton.addHyBlur(icon)
                    } else {
                        icon.background = if (icon.drawable != null) BlurButton.setNewBackgroundBlur(icon) else null
                    }
                    return@createAfterHook
                }

                val shortcutViewLeft = controller.getObjectFieldAs<ImageView>("shortcutViewLeft")
                val shortcutViewRight = controller.getObjectFieldAs<ImageView>("shortcutViewRight")

                if (hyperBlur) {
                    BlurButton.addHyBlur(shortcutViewLeft)
                    BlurButton.addHyBlur(shortcutViewRight)
                } else {
                    val entity = it.args.firstOrNull() ?: return@createAfterHook
                    if (ShortcutEntity(entity).drawable != null) {
                        shortcutViewLeft.background =
                            BlurButton.setNewBackgroundBlur(shortcutViewLeft)
                        shortcutViewRight.background =
                            BlurButton.setNewBackgroundBlur(shortcutViewRight)
                    } else {
                        shortcutViewLeft.background = null
                        shortcutViewRight.background = null
                    }
                }
            }
    }
}
