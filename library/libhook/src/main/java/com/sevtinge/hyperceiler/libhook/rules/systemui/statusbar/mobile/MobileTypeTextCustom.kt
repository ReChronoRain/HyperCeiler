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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.mobile

import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findAllMethods
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHooks

object MobileTypeTextCustom : BaseHook() {
    override fun init() {
        val interactorClass = loadClassOrNull(
            "com.android.systemui.statusbar.pipeline.mobile.domain.interactor.MiuiMobileIconInteractorImpl"
        ) ?: return
        val methods = interactorClass.findAllMethods {
            filter {
                name == "getMobileTypeName" &&
                    returnType == String::class.java &&
                    parameterCount > 0 &&
                    parameterTypes[0] == Int::class.javaPrimitiveType
            }
        }
        if (methods.isEmpty()) {
            XposedLog.w(TAG, lpparam.packageName, "getMobileTypeName not found in ${interactorClass.name}")
            return
        }
        methods.createHooks {
            after {
                val customText = PrefsBridge.getString("system_ui_status_bar_mobile_type_custom", "")
                if (customText.isNotEmpty()) {
                    it.result = customText
                }
            }
        }
    }
}
