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
package com.sevtinge.hyperceiler.libhook.rules.systemui.other

import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook

// by ljlvink
object RemoveMiuiMultiWinSwitch : BaseHook() {
    private const val CLASS_MIUI_DECORATION_DOT =
        "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationDot"
    private const val CLASS_MIUI_BASE_WINDOW_DECORATION =
        "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.MiuiBaseWindowDecoration"

    override fun init() {
        val decorationDotClass = loadClassOrNull(CLASS_MIUI_DECORATION_DOT, classLoader)
        if (decorationDotClass != null) {
            val targetMethod = decorationDotClass.findMethodOrNull { name("createHandleMenu") }
                ?: decorationDotClass.findMethodOrNull { name("handleCaptionClicked") }
            if (targetMethod == null) {
                XposedLog.e(
                    TAG, packageName,
                    "Target method not found on $CLASS_MIUI_DECORATION_DOT"
                )
                return
            }
            targetMethod.createHook {
                returnConstant(null)
            }
            return
        }

        if (!isMoreAndroidVersion(36)) {
            val baseDecorClass = loadClassOrNull(CLASS_MIUI_BASE_WINDOW_DECORATION, classLoader)
            val shouldHideCaption = baseDecorClass?.findMethodOrNull { name("shouldHideCaption") }
            if (shouldHideCaption != null) {
                shouldHideCaption.createHook {
                    returnConstant(true)
                }
                return
            }
        }

        XposedLog.e(
            TAG, packageName,
            "Target class not found for RemoveMiuiMultiWinSwitch, classLoader=$classLoader"
        )
    }
}
