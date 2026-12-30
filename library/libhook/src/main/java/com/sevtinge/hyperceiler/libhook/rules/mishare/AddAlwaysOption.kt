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
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import org.luckypray.dexkit.query.enums.StringMatchType

/**
 * 选中“所有人（始终）”时跳过小米互传的十分钟自动关闭计时。
 */
object AddAlwaysOption : BaseHook() {
    private const val TAG = "MiShareAddAlwaysOption"

    private val autoCloseClass by lazy {
        optionalMember<Class<*>>("autoClose") { bridge ->
            bridge.findClass {
                matcher {
                    addUsingString("AutoClose", StringMatchType.Equals)
                    addUsingString("stopAdvertAll timeout. try stop ", StringMatchType.Equals)
                }
            }.singleOrNull()
        }
    }

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        autoCloseClass
        return true
    }

    override fun init() {
        val clz = autoCloseClass ?: run {
            XposedLog.w(TAG, "MiShare AutoClose class not found")
            return
        }
        hookAutoClose(clz)
    }

    private fun hookAutoClose(clz: Class<*>) {
        val context = MiShareState.appContext()
        listOf("f", "d", "h").forEach { methodName ->
            hookAutoCloseMethod(clz, methodName, context)
        }
    }

    private fun hookAutoCloseMethod(clz: Class<*>, methodName: String, context: Context?) {
        clz.declaredMethods.firstOrNull {
            it.name == methodName && it.parameterCount == 0
        }?.createBeforeHook {
            if (MiShareState.isAlwaysSelected(context)) {
                it.result = null
            }
        }
    }
}
