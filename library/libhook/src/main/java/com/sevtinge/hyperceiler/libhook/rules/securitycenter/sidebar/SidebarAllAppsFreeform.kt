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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar

import android.content.Context
import android.content.Intent
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

/** Allows all installed launchable apps to be opened in freeform from the global sidebar. */
object SidebarAllAppsFreeform : BaseHook() {
    override fun useDexKit() = true

    private var freeformListMethod: Method? = null

    override fun initDexKit(): Boolean {
        freeformListMethod = optionalMember("SidebarFreeformSuggestionList") {
            it.findMethod {
                matcher {
                    returnType = "java.util.List"
                    paramTypes = listOf("android.content.Context")
                    addUsingString("getFreeformSuggestionList", StringMatchType.Equals)
                    addUsingString("android.util.MiuiMultiWindowUtils", StringMatchType.Equals)
                }
            }.singleOrNull()
        }
        return true
    }

    override fun init() {
        freeformListMethod?.createAfterHook { param ->
            val context = param.args.getOrNull(0) as? Context
            if (context != null) {
                param.result = mergeLaunchablePackages(context, param.result as? List<*>)
            }
        }
    }

    private fun mergeLaunchablePackages(context: Context, original: List<*>?): ArrayList<String> {
        val merged = LinkedHashSet<String>()
        if (original != null) {
            for (item in original) {
                if (item is String && item.isNotBlank()) {
                    merged.add(item)
                }
            }
        }
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = runCatching {
            context.packageManager.queryIntentActivities(launchIntent, 0)
        }.getOrNull()
        if (activities != null) {
            for (info in activities) {
                val pkg = info.activityInfo?.packageName
                if (!pkg.isNullOrBlank()) {
                    merged.add(pkg)
                }
            }
        }
        return ArrayList(merged)
    }
}
