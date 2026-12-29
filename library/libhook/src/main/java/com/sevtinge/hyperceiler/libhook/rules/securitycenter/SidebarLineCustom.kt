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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter

import android.content.res.Resources
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion

object SidebarLineColors {
    const val PACKAGE = "com.miui.securitycenter"
    const val BASE = "sidebar_line_color"

    @JvmStatic
    fun supported(res: Resources): Boolean = try {
        listOf(BASE, "${BASE}_dark", "${BASE}_light").all { name ->
            val id = res.getIdentifier(name, "color", PACKAGE)
            if (id == 0 || res.getResourcePackageName(id) != PACKAGE) false else {
                res.getColor(id, null)
                true
            }
        }
    } catch (_: RuntimeException) {
        false
    }
}

object SidebarLineCustom : BaseHook() {
    override fun init() {
        val default = PrefsBridge.getInt("security_center_sidebar_line_color_default", -1294740525)
        val dark = PrefsBridge.getInt("security_center_sidebar_line_color_dark", -6842473)
        val light = PrefsBridge.getInt("security_center_sidebar_line_color_light", -872415232)
        val pkg = SidebarLineColors.PACKAGE
        val base = SidebarLineColors.BASE
        if (!isHyperOSVersion(4f)) {
            setResReplacement(pkg, "color", base, default)
            setResReplacement(pkg, "color", "${base}_dark", light)
            setResReplacement(pkg, "color", "${base}_light", dark)
            return
        }

        runOnApplicationAttach { context ->
            if (context.packageName != pkg || !SidebarLineColors.supported(context.resources)) {
                return@runOnApplicationAttach
            }
            // RegionSamplingImageView passes the background darkness to the drawable.
            // These preferences store ARGB values, not IDs in the module resource table.
            try {
                setObjectReplacement(pkg, "color", base, default)
                setObjectReplacement(pkg, "color", "${base}_dark", dark)
                setObjectReplacement(pkg, "color", "${base}_light", light)
            } catch (error: RuntimeException) {
                XposedLog.e(TAG, pkg, "Sidebar color registration failed", error)
            }
        }
    }
}
