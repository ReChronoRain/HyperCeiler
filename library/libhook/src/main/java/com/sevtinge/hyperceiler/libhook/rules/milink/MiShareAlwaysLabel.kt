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
package com.sevtinge.hyperceiler.libhook.rules.milink

import android.content.Context
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.mishare.MiShareState
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * “设备互联”页只读取 mishare_switch_status，状态 2 会固定显示“所有人（10分钟）”。
 * 选中“所有人（始终）”后，在该页刷新结束时覆盖文案。
 */
object MiShareAlwaysLabel : BaseHook() {
    private const val TAG = "MiLinkMiShareAlwaysLabel"

    private val updateMiShareState by lazy {
        optionalMember<Method>("miShareStateText") { bridge ->
            bridge.findMethod {
                matcher {
                    paramCount = 0
                    addUsingString("MiShareTextPreference: state: ", StringMatchType.Equals)
                }
            }.singleOrNull()
        }
    }

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        updateMiShareState
        return true
    }

    override fun init() {
        val method = updateMiShareState ?: run {
            XposedLog.w(TAG, "MiLink MiShare state method not found")
            return
        }
        val field = findPreferenceField(method) ?: run {
            XposedLog.w(TAG, "MiLink MiShare TextPreference field not found")
            return
        }
        hookUpdateState(method, field)
    }

    private fun findPreferenceField(method: Method): Field? =
        generateSequence(method.declaringClass) { it.superclass }
            .flatMap { it.declaredFields.asSequence() }
            .firstOrNull { it.type.name == "miuix.preference.TextPreference" }
            ?.apply { isAccessible = true }

    private fun hookUpdateState(method: Method, field: Field) {
        method.createAfterHook { param ->
            val preference = runCatching { field.get(param.thisObject) }.getOrNull()
            if (preference != null) {
                val context = MiShareState.contextOf(preference)
                if (context != null) {
                    updateLabelIfNeeded(preference, context)
                }
            }
        }
    }

    private fun updateLabelIfNeeded(preference: Any, context: Context) {
        if (MiShareState.switchStatus(context) != 2) return
        if (!MiShareState.isAlwaysSelected(context)) return
        runCatching {
            preference.callMethod("setText", labelText(context))
        }.onFailure {
            XposedLog.w(TAG, "Failed to update MiShare label: ${it.message}")
        }
    }

    private fun labelText(context: Context): String =
        if (MiShareState.isChinese(context)) "所有人（始终）" else "Everyone (always)"
}
