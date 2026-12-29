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
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen

import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setObjectField
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook

// https://github.com/HowieHChen/XiaomiHelper/blob/a30d5a6/app/src/main/kotlin/dev/lackluster/mihelper/hook/rules/systemui/lockscreen/KeepNotification.kt
object KeepNotification : BaseHook() {
    private const val ROOT = "com.android.systemui.statusbar.notification."

    override fun init() {
        val history = if (isMoreHyperOSVersion(4f)) resolveHistory() else null
        if (history != null) {
            checkNotNull(hookMethod(history.filter, object : IMethodHook {
                override fun before(param: HookParam) {
                    if (param.isSkipped) return
                    try {
                        history.clearIfShown(param.args[0])
                    } catch (error: IllegalAccessException) {
                        debugCallbackError("Keyguard notification history", error)
                    }
                }
            }))
            return
        }

        // Older providers and builds without the shared filter still use the original entry point.
        loadClass(ROOT + "interruption.KeyguardNotificationVisibilityProviderImpl")
            .findMethod { name("shouldHideNotification") }
            .createBeforeHook {
                val notificationEntry = it.args[0] ?: return@createBeforeHook
                val mSbn = notificationEntry.getObjectField("mSbn") ?: return@createBeforeHook
                mSbn.setObjectField("mHasShownAfterUnlock", false)
            }
    }

    private fun resolveHistory(): KeyguardHistory? {
        val controller = findClassIfExists(ROOT + "policy.NotificationFilterController") ?: return null
        val entry = findClassIfExists(ROOT + "collection.NotificationEntry") ?: return null
        return try {
            KeyguardHistory.resolve(controller, entry)
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }
}
