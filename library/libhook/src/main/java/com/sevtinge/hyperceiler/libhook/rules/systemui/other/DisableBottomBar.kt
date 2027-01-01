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

import android.view.View
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs
import java.util.WeakHashMap

object DisableBottomBar : BaseHook() {
    private const val CLASS_MIUI_DECORATION_INFO =
        "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationInfo"
    private const val CLASS_MIUI_DECORATION_BOTTOM =
        "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationBottom"
    private const val CLASS_MIUI_BOTTOM_DECORATION =
        "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.MiuiBottomDecoration"
    private const val WINDOWING_MODE_FREEFORM = 5

    private val lastAlpha = WeakHashMap<View, Float>()

    override fun init() {
        val decorationInfoClass = loadClassOrNull(CLASS_MIUI_DECORATION_INFO, classLoader)
        val decorationBottomClass = loadClassOrNull(CLASS_MIUI_DECORATION_BOTTOM, classLoader)
        if (decorationInfoClass != null || decorationBottomClass != null) {
            // 隐藏小窗小白条，外加沉浸
            decorationInfoClass?.findMethodOrNull { name("getFreeformBottomCaptionHeight") }
                ?.createHook {
                    returnConstant(0)
                }

            decorationBottomClass?.findMethodOrNull { name("shouldShowCaption") }
                ?.createHook {
                    before {
                        val mode = it.thisObject.getObjectFieldOrNullAs<Int>("mWindowingMode")
                        if (mode == WINDOWING_MODE_FREEFORM) {
                            it.result = false
                        }
                    }
                }

            decorationBottomClass?.findMethodOrNull { name("getBottomCaptionHeight") }
                ?.createHook {
                    after {
                        val mode = it.thisObject.getObjectFieldOrNullAs<Int>("mWindowingMode")
                        val host = it.thisObject.getObjectFieldOrNull("mMiuiDecorationRootViewHost")
                        val view = host?.getObjectFieldOrNullAs<View>("mMiuiDecorationBottomView")
                            ?: host?.getObjectFieldOrNullAs<View>("mRootView")
                        if (mode != null && view != null) {
                            val desiredAlpha = if (mode == WINDOWING_MODE_FREEFORM) 0f else 1f
                            val prev = lastAlpha[view]
                            if (prev == null || prev != desiredAlpha) {
                                lastAlpha[view] = desiredAlpha
                                view.post {
                                    view.alpha = desiredAlpha
                                }
                            }
                        }
                    }
                }
            return
        }

        if (!isMoreAndroidVersion(36)) {
            val legacyBottomClass = loadClassOrNull(CLASS_MIUI_BOTTOM_DECORATION, classLoader)
            val createBottomCaption = legacyBottomClass?.findMethodOrNull { name("createBottomCaption") }
            if (createBottomCaption != null) {
                createBottomCaption.createHook {
                    returnConstant(null)
                }
                return
            }
        }

        XposedLog.e(
            TAG, packageName,
            "Target class not found for DisableBottomBar, classLoader=$classLoader"
        )
    }
}
