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
        if (preferenceKey(param.args[0]) != MiShareState.PREFERENCE_KEY) return
        val value = param.args[1] as? String
        val context = MiShareState.contextOf(param.thisObject) ?: MiShareState.appContext()
        if (value == MiShareState.ALWAYS_VALUE) {
            MiShareState.setAlwaysSelected(context, true)
            setSwitchState(2)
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
        val pref = findPreference(fragment) ?: return
        val context = MiShareState.contextOf(fragment) ?: MiShareState.appContext() ?: return
        val entries = buildEntries(context)
        val values = arrayOf<CharSequence>(
            MiShareState.SAME_ACCOUNT_VALUE,
            MiShareState.ALL_DEVICE_VALUE,
            MiShareState.ALWAYS_VALUE,
            MiShareState.CLOSE_VALUE
        )
        if (!setEntryArrays(pref, entries, values)) {
            XposedLog.w(TAG, "MiShare DropDownPreference setters not found")
            return
        }
        applySelection(fragment)
    }

    private fun buildEntries(context: Context): Array<CharSequence> = arrayOf(
        hostString(context, "switch_mode_sameaccount", "From this account"),
        hostString(context, "switch_mode_all", "From anyone (for 10 mins)", 10),
        if (MiShareState.isChinese(context)) "所有人（始终）" else "Everyone (always)",
        hostString(context, "switch_mode_close_os3", "Off")
    )

    private fun setEntryArrays(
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

    private fun applySelection(fragment: Any?) {
        val pref = findPreference(fragment) ?: return
        val context = MiShareState.contextOf(fragment) ?: MiShareState.appContext() ?: return
        val status = MiShareState.switchStatus(context)
        if (status == -1) return
        setPreferenceValue(pref, resolveSelectedValue(status, MiShareState.isAlwaysSelected(context)))
    }

    private fun resolveSelectedValue(status: Int, alwaysSelected: Boolean): String = when {
        status == 2 && alwaysSelected -> MiShareState.ALWAYS_VALUE
        status == 2 -> MiShareState.ALL_DEVICE_VALUE
        status == 1 -> MiShareState.SAME_ACCOUNT_VALUE
        else -> MiShareState.CLOSE_VALUE
    }

    private fun setPreferenceValue(pref: Any, value: String) {
        pref.javaClass.methods.firstOrNull {
            it.name == "setValue" && it.parameterCount == 1
        }?.invoke(pref, value)
    }

    private fun preferenceKey(pref: Any?): String? = runCatching {
        pref?.javaClass?.methods?.firstOrNull {
            (it.name == "T" || it.name == "getKey") && it.parameterCount == 0
        }?.invoke(pref) as? String
    }.getOrNull()

    private fun setSwitchState(state: Int) {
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

    private fun findPreference(fragment: Any?): Any? {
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
