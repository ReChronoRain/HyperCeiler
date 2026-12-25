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
package com.sevtinge.hyperceiler.libhook.rules.mishare

import android.content.Context
import android.provider.Settings
import com.sevtinge.hyperceiler.common.log.XposedLog
import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed

internal object MiShareState {
    const val SELECTED_KEY = "mishare_switch_always_selected"
    const val SWITCH_STATUS_KEY = "mishare_switch_status"
    const val PREFERENCE_KEY = "pref_key_enable_xiaomi_transfer_lyra"
    const val SAME_ACCOUNT_VALUE = "receive_same_account"
    const val ALL_DEVICE_VALUE = "receive_all_device"
    const val ALWAYS_VALUE = "receive_all_device_always"
    const val CLOSE_VALUE = "receive_close"

    fun appContext(): Context? = runCatching { EzXposed.appContextOrNull }.getOrNull()

    fun switchStatus(context: Context? = appContext()): Int {
        if (context == null) return -1
        return runCatching {
            Settings.System.getInt(context.contentResolver, SWITCH_STATUS_KEY, -1)
        }.getOrDefault(-1)
    }

    fun isAlwaysSelected(context: Context? = appContext()): Boolean {
        if (context == null) return false
        return runCatching {
            Settings.System.getInt(context.contentResolver, SELECTED_KEY, 0) == 1
        }.getOrDefault(false)
    }

    fun setAlwaysSelected(context: Context?, selected: Boolean) {
        if (context == null) return
        runCatching {
            Settings.System.putInt(context.contentResolver, SELECTED_KEY, if (selected) 1 else 0)
        }.onFailure {
            XposedLog.w("MiShareState", "Failed to write $SELECTED_KEY: ${it.message}")
        }
    }

    fun contextOf(obj: Any?): Context? = runCatching {
        obj?.javaClass?.methods
            ?.firstOrNull { it.name == "getContext" && it.parameterCount == 0 }
            ?.invoke(obj) as? Context
    }.getOrNull()

    fun isChinese(context: Context): Boolean =
        context.resources.configuration.locales[0].language.startsWith("zh")
}
