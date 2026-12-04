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
package com.sevtinge.hyperceiler.libhook.rules.home.recent

import android.content.ComponentName
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import java.lang.reflect.Field

object HideRecentCard : BaseHook() {
    private fun resolveField(clazz: Class<*>, name: String): Field? {
        var cur: Class<*>? = clazz
        while (cur != null && cur != Any::class.java) {
            try {
                return cur.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                cur = cur.superclass
            }
        }
        return null
    }

    override fun init() {
        val selectedApps = HashSet(PrefsBridge.getStringSet("home_recent_hide_card"))
        if (selectedApps.isEmpty()) return

        val groupedInfoClass = findClass("com.android.systemui.shared.recents.model.GroupedRecentTaskInfoCompat")
        val mainTaskInfoField = resolveField(groupedInfoClass, "mMainTaskInfo")
        var realActivityField: Field? = null

        findClass("com.android.systemui.shared.recents.system.ActivityManagerWrapper")
            .findMethod {
                name("needRemoveTask")
                parameterTypes(groupedInfoClass)
            }.createAfterHook { param ->
                val groupedInfo = param.args[0] ?: return@createAfterHook
                val mainTaskInfo = if (mainTaskInfoField != null) {
                    mainTaskInfoField.get(groupedInfo)
                } else {
                    groupedInfo.getObjectField("mMainTaskInfo")
                } ?: return@createAfterHook

                val realActivity = (realActivityField ?: resolveField(mainTaskInfo.javaClass, "realActivity")?.also {
                    realActivityField = it
                })?.get(mainTaskInfo) ?: mainTaskInfo.getObjectField("realActivity")

                val pkgName = when (realActivity) {
                    is ComponentName -> realActivity.packageName
                    null -> null
                    else -> realActivity.callMethod("getPackageName") as? String
                }
                if (pkgName != null && selectedApps.contains(pkgName)) {
                    param.result = true
                }
            }
    }
}