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
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui

import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import org.json.JSONObject

object FlashLightNotificationColor : BaseHook() {
    private const val METHOD_GET_EXTRA_MIUI_FOCUS_PARAM = "getExtraMiuiFocusParam"

    override fun init() {
        val targetClass = loadClassOrNull("miui.systemui.flashlight.NotificationManager")
            ?.takeIf { it.findMethodOrNull { name(METHOD_GET_EXTRA_MIUI_FOCUS_PARAM) } != null }
            ?: loadClassOrNull("miui.systemui.flashlight.MiFlashlightManager")
                ?.takeIf { it.findMethodOrNull { name(METHOD_GET_EXTRA_MIUI_FOCUS_PARAM) } != null }
            ?: return

        val targetMethod = targetClass.findMethodOrNull { name(METHOD_GET_EXTRA_MIUI_FOCUS_PARAM) } ?: return
        runCatching { deoptimizeMethods(targetClass, "showNotification") }

        targetMethod.createAfterHook { param ->
            (param.result as? String)?.let { raw ->
                stripHardcodedColors(raw)?.let { updated ->
                    param.result = updated
                }
            }
        }
    }

    private fun stripHardcodedColors(raw: String): String? {
        return runCatching {
            val root = JSONObject(raw)
            root.optJSONObject("param_v2")?.let { paramV2 ->
                paramV2.optJSONObject("baseInfo")?.apply {
                    put("colorTitle", "")
                    put("colorContent", "")
                    put("colorSubContent", "")
                }

                paramV2.optJSONObject("bgInfo")?.apply {
                    put("colorBg", "")
                }

                paramV2.optJSONArray("actions")?.let { actions ->
                    for (i in 0 until actions.length()) {
                        actions.optJSONObject(i)?.apply {
                            remove("actionTitleColor")
                            remove("actionBgColor")
                            remove("actionBgPressColor")
                        }
                    }
                }

                root.toString()
            }
        }.getOrNull()
    }
}
