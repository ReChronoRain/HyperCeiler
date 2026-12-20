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

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.util.ArrayMap
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField

/**
 * Allows all launchable installed apps in SecurityCenter bubble notification settings.
 */
class RemoveConversationBubbleSettingsRestriction : BaseHook() {
    @SuppressLint("PrivateApi")
    override fun init() {
        val classBubbleApp = loadClass("com.miui.bubbles.settings.BubbleApp")
        val bubbleAppCtor = classBubbleApp.getConstructor(String::class.java, Int::class.java)
        val setChecked = classBubbleApp.getMethod("setChecked", Boolean::class.java)

        loadClass("com.miui.bubbles.settings.BubblesSettings")
            .findMethod { name("getDefaultBubbles") }
            .createHook {
                after { param ->
                    val context = param.thisObject.getObjectField("mContext") as? Context
                    if (context != null) {
                        val userId = param.thisObject.getObjectField("mCurrentUserId") as Int
                        @Suppress("UNCHECKED_CAST")
                        val resultMap = (param.result as? ArrayMap<String, Any>) ?: ArrayMap()
                        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                        val launchableApps = context.packageManager.queryIntentActivities(launcherIntent, 0)
                        for (resolveInfo in launchableApps) {
                            val pkg = resolveInfo.activityInfo?.packageName
                            if (!pkg.isNullOrEmpty() && !resultMap.containsKey(pkg)) {
                                val bubbleApp = bubbleAppCtor.newInstance(pkg, userId)
                                setChecked.invoke(bubbleApp, true)
                                resultMap[pkg] = bubbleApp
                            }
                        }
                        param.result = resultMap
                    }
                }
            }
    }
}
