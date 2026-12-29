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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.other

import android.provider.Settings
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook

object NoLowBatteryWarning : BaseHook() {
    override fun init() {
        // OS4 reads the dialog flag as an Int and the sound URI as a nullable String.
        // Keep other accessors on their original conversion and fallback paths.
        hookAllMethods(Settings.System::class.java, "getInt", object : IMethodHook {
            override fun before(param: HookParam) {
                if (param.args.getOrNull(1) == "low_battery_dialog_disabled") param.result = 1
            }
        })
        hookAllMethods(Settings.System::class.java, "getString", object : IMethodHook {
            override fun before(param: HookParam) {
                if (param.args.getOrNull(1) == "low_battery_sound") param.result = null
            }
        })
    }
}
