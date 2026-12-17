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

import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import org.luckypray.dexkit.query.enums.StringMatchType

/**
 * 在小米互传的接收状态下拉框中增加“所有人（始终）”选项。
 */
object AddAlwaysOptionUi : BaseHook() {
    private const val TAG = "MiShareAddAlwaysOptionUi"

    private val settingsFragment by lazy {
        optionalMember<Class<*>>("settingsFragment") { bridge ->
            bridge.findClass {
                matcher {
                    addUsingString(MiShareState.PREFERENCE_KEY, StringMatchType.Equals)
                }
            }.singleOrNull()
        }
    }

    private val switchHelper by lazy {
        optionalMember<Class<*>>("switchHelper") { bridge ->
            bridge.findClass {
                matcher {
                    addUsingString("MiShareSwitchHelper", StringMatchType.Equals)
                }
            }.singleOrNull()
        }
    }

    private val tileHelper by lazy {
        optionalMember<Class<*>>("tileHelper") { bridge ->
            bridge.findClass {
                matcher {
                    addUsingString("MiShareTileServiceL", StringMatchType.Equals)
                }
            }.singleOrNull()
        }
    }

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        settingsFragment
        switchHelper
        tileHelper
        return true
    }

    override fun init() {
        hookSettingsFragment()
        hookSwitchHelper()
        hookTileHelper()
    }

    private fun hookSettingsFragment() {
        val clz = settingsFragment ?: return
        clz.declaredMethods.firstOrNull {
            it.name == "g2" && it.parameterCount == 2
        }?.createAfterHook {
            injectEntries(it.thisObject)
        }
        clz.declaredMethods.firstOrNull {
            it.name == "B3" && it.parameterCount == 0
        }?.createAfterHook {
            applySelection(it.thisObject)
        }
        clz.declaredMethods.firstOrNull {
            it.name == "g" && it.parameterCount == 2
        }?.createBeforeHook { param ->
            handlePreferenceChange(param)
        }
    }

    private fun handlePreferenceChange(param: HookParam) {
        if (MiShareUiUtils.preferenceKey(param.args[0]) != MiShareState.PREFERENCE_KEY) return
        val value = param.args[1] as? String
        val context = MiShareState.contextOf(param.thisObject) ?: MiShareState.appContext()
        if (value == MiShareState.ALWAYS_VALUE) {
            MiShareState.setAlwaysSelected(context, true)
            MiShareUiUtils.setSwitchState(switchHelper, 2)
            param.result = true
        } else {
            MiShareState.setAlwaysSelected(context, false)
        }
    }

    private fun hookSwitchHelper() {
        switchHelper?.declaredMethods?.filter {
            (it.name == "a" || it.name == "d") && it.parameterCount == 1 &&
                it.parameterTypes[0] == Int::class.javaPrimitiveType
        }?.forEach { method ->
            method.createAfterHook { param ->
                clearIfNotAlways(param.args[0] as? Int)
            }
        }
    }

    private fun clearIfNotAlways(state: Int?) {
        if (state != 2) {
            MiShareState.setAlwaysSelected(MiShareState.appContext(), false)
        }
    }

    private fun hookTileHelper() {
        tileHelper?.declaredMethods?.firstOrNull {
            it.name == "b" && it.parameterCount == 1 &&
                it.parameterTypes[0] == Boolean::class.javaPrimitiveType
        }?.createAfterHook {
            MiShareState.setAlwaysSelected(MiShareState.appContext(), false)
        }
    }

    private fun injectEntries(fragment: Any?) {
        val pref = MiShareUiUtils.findPreference(fragment) ?: return
        val context = MiShareState.contextOf(fragment) ?: MiShareState.appContext() ?: return
        val entries = MiShareUiUtils.buildEntries(context)
        val values = arrayOf<CharSequence>(
            MiShareState.SAME_ACCOUNT_VALUE,
            MiShareState.ALL_DEVICE_VALUE,
            MiShareState.ALWAYS_VALUE,
            MiShareState.CLOSE_VALUE
        )
        if (!MiShareUiUtils.setEntryArrays(pref, entries, values)) {
            XposedLog.w(TAG, "MiShare DropDownPreference setters not found")
            return
        }
        applySelection(fragment)
    }

    private fun applySelection(fragment: Any?) {
        val pref = MiShareUiUtils.findPreference(fragment) ?: return
        val context = MiShareState.contextOf(fragment) ?: MiShareState.appContext() ?: return
        val status = MiShareState.switchStatus(context)
        if (status == -1) return
        MiShareUiUtils.setPreferenceValue(
            pref,
            MiShareUiUtils.resolveSelectedValue(status, MiShareState.isAlwaysSelected(context))
        )
    }
}
