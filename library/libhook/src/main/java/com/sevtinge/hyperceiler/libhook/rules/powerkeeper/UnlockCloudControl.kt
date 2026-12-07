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
package com.sevtinge.hyperceiler.libhook.rules.powerkeeper

import android.content.Context
import android.content.Intent
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Field

object UnlockCloudControl : BaseHook() {
    override fun init() {
        val receiverClass = loadClassOrNull("com.miui.powerkeeper.cloudcontrol.CloudUpdateReceiver")
            ?: return
        val miuiBuildClass = loadClassOrNull("miui.os.Build") ?: return
        val stableField: Field = runCatching {
            miuiBuildClass.getDeclaredField("IS_STABLE_VERSION").apply { isAccessible = true }
        }.getOrNull() ?: return

        val onReceiveMethod = runCatching {
            receiverClass.findMethod {
                name("onReceive")
                parameterTypes(Context::class.java, Intent::class.java)
            }
        }.getOrNull() ?: return

        val savedStable = ThreadLocal<Boolean?>()
        onReceiveMethod.createHook {
            before {
                runCatching {
                    val wasStable = stableField.getBoolean(null)
                    if (wasStable) {
                        stableField.setBoolean(null, false)
                        savedStable.set(true)
                    }
                }.onFailure {
                    XposedLog.w(TAG, lpparam.packageName, "Failed to override IS_STABLE_VERSION: ${it.message}")
                }
            }
            after {
                if (savedStable.get() == true) {
                    savedStable.remove()
                    runCatching {
                        stableField.setBoolean(null, true)
                    }.onFailure {
                        XposedLog.w(TAG, lpparam.packageName, "Failed to restore IS_STABLE_VERSION: ${it.message}")
                    }
                }
            }
        }
    }
}
