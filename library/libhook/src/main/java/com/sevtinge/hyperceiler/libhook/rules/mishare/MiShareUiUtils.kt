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
import com.sevtinge.hyperceiler.common.log.XposedLog

internal object MiShareUiUtils {
    private const val TAG = "MiShareUiUtils"

    fun buildEntries(context: Context): Array<CharSequence> = arrayOf(
        hostString(context, "switch_mode_sameaccount", "From this account"),
        hostString(context, "switch_mode_all", "From anyone (for 10 mins)", 10),
        if (MiShareState.isChinese(context)) "所有人（始终）" else "Everyone (always)",
        hostString(context, "switch_mode_close_os3", "Off")
    )

    fun setEntryArrays(
        pref: Any,
        entries: Array<CharSequence>,
        values: Array<CharSequence>
    ): Boolean {
        val setEntries = pref.javaClass.methods.firstOrNull {
            (it.name == "G1" || it.name == "setEntries") && it.parameterCount == 1
        }
        val setEntryValues = pref.javaClass.methods.firstOrNull {
            (it.name == "H1" || it.name == "setEntryValues") && it.parameterCount == 1
        }
        if (setEntries == null || setEntryValues == null) return false
        setEntries.invoke(pref, entries as Any)
        setEntryValues.invoke(pref, values as Any)
        return true
    }

    fun resolveSelectedValue(status: Int, alwaysSelected: Boolean): String = when {
        status == 2 && alwaysSelected -> MiShareState.ALWAYS_VALUE
        status == 2 -> MiShareState.ALL_DEVICE_VALUE
        status == 1 -> MiShareState.SAME_ACCOUNT_VALUE
        else -> MiShareState.CLOSE_VALUE
    }

    fun setPreferenceValue(pref: Any, value: String) {
        pref.javaClass.methods.firstOrNull {
            it.name == "setValue" && it.parameterCount == 1
        }?.invoke(pref, value)
    }

    fun preferenceKey(pref: Any?): String? = runCatching {
        pref?.javaClass?.methods?.firstOrNull {
            (it.name == "T" || it.name == "getKey") && it.parameterCount == 0
        }?.invoke(pref) as? String
    }.getOrNull()

    fun setSwitchState(switchHelper: Class<*>?, state: Int) {
        val method = switchHelper?.declaredMethods?.firstOrNull {
            it.name == "a" && it.parameterCount == 1 &&
                it.parameterTypes[0] == Int::class.javaPrimitiveType
        } ?: return
        runCatching {
            method.isAccessible = true
            method.invoke(null, state)
        }.onFailure {
            XposedLog.w(TAG, "Failed to set MiShare switch state: ${it.message}")
        }
    }

    fun findPreference(fragment: Any?): Any? {
        if (fragment == null) return null
        return findPreferenceByMethod(fragment) ?: findPreferenceByField(fragment)
    }

    private fun findPreferenceByMethod(fragment: Any): Any? = runCatching {
        fragment.javaClass.methods.firstOrNull {
            it.name == "findPreference" && it.parameterCount == 1
        }?.invoke(fragment, MiShareState.PREFERENCE_KEY)
    }.getOrNull()

    private fun findPreferenceByField(fragment: Any): Any? = runCatching {
        generateSequence(fragment.javaClass) { it.superclass }
            .flatMap { it.declaredFields.asSequence() }
            .firstOrNull { it.type.name == "miuix.preference.DropDownPreference" }
            ?.apply { isAccessible = true }
            ?.get(fragment)
    }.getOrNull()

    private fun hostString(context: Context, name: String, fallback: String, vararg args: Any): String {
        val id = context.resources.getIdentifier(name, "string", context.packageName)
        return if (id != 0) {
            if (args.isEmpty()) context.getString(id) else context.getString(id, *args)
        } else {
            fallback
        }
    }
}
