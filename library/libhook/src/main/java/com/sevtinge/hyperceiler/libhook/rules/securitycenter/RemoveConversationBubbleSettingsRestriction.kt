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
import android.util.ArrayMap
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import org.lsposed.hiddenapibypass.HiddenApiBypass

class RemoveConversationBubbleSettingsRestriction : BaseHook() {
    @SuppressLint("PrivateApi")
    override fun init() {
        loadClass("com.miui.bubbles.settings.BubblesSettings").findMethod {
            name("getDefaultBubbles")
        }.createHook {
            after { param ->
                if (param.hasThrowable || param.isSkipped) return@after
                @Suppress("UNCHECKED_CAST")
                val defaults = param.result as? ArrayMap<String, Any> ?: return@after
                try {
                    val context = param.thisObject.getObjectField("mContext") as? Context ?: return@after
                    val user = param.thisObject.getObjectField("mCurrentUserId") as? Int ?: return@after
                    val suggestions = HiddenApiBypass.invoke(
                        Class.forName("android.util.MiuiMultiWindowUtils"),
                        null, "getFreeformSuggestionList", context
                    ) as? List<*> ?: return@after
                    if (suggestions.isEmpty()) return@after
                    val appClass = loadClass("com.miui.bubbles.settings.BubbleApp")
                    val merged = mergeBubbleApps(defaults, suggestions, user, appClass)
                    if (merged !== defaults) param.result = merged
                } catch (error: Exception) {
                    debugCallbackError("Expand bubble app choices", error)
                } catch (error: LinkageError) {
                    debugCallbackError("Resolve bubble settings API", error)
                }
            }
        }
    }
}

// Keep the OEM map intact on incompatible builds. Security Center applies saved
// choices after getDefaultBubbles, so newly eligible apps must start unchecked.
private fun mergeBubbleApps(
    defaults: ArrayMap<String, Any>,
    suggestions: List<*>,
    userId: Int,
    bubbleClass: Class<*>
): ArrayMap<String, Any> {
    val first = suggestions.indexOfFirst { it is String && it.isNotBlank() && it !in defaults }
    if (first < 0) return defaults

    val constructor = bubbleClass.getConstructor(String::class.java, Int::class.java)
    val setChecked = bubbleClass.getMethod("setChecked", Boolean::class.java)
    val merged = ArrayMap(defaults)
    for (pkg in suggestions.listIterator(first)) {
        if (pkg !is String || pkg.isBlank() || pkg in merged) continue
        val app = constructor.newInstance(pkg, userId)
        setChecked.invoke(app, false)
        merged[pkg] = app
    }
    return merged
}
