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
package com.sevtinge.hyperceiler.libhook.safecrash

import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.utils.api.PropUtils

object CrashScope {
    const val PROP_SAFE_MODE: String = "persist.service.hyperceiler.crash.report"

    // 包名 -> 简写别名
    private val scopeMap: Map<String, String> by lazy {
        mapOf(
            "com.android.systemui" to "systemui",
            "com.android.settings" to "settings",
            "com.miui.home" to "home",
            "com.miui.securitycenter" to "center",
            "com.hchen.demo" to "demo"
        )
    }

    private val safeModeConfigMap: Map<String, String> by lazy {
        mapOf(
            "com.android.systemui" to "system_ui_safe_mode_enable",
            "com.miui.home" to "home_safe_mode_enable",
            "com.android.settings" to "system_settings_safe_mode_enable",
            "com.miui.securitycenter" to "security_center_safe_mode_enable",
            "com.hchen.demo" to "demo_safe_mode_enable"
        )
    }

    // 系统设置开关写入 system_settings_safe_mode_enable，旧版却读取 settings_safe_mode_enable。
    // 升级后沿用已保存的旧值，关闭时一起清理，避免再次进入安全模式。
    private const val LEGACY_SETTINGS_KEY = "settings_safe_mode_enable"

    // 简写别名 -> 包名
    private val swappedMap: Map<String, String> by lazy {
        scopeMap.entries.associate { (k, v) -> v to k }
    }

    @JvmStatic
    fun getAlias(packageName: String): String? = scopeMap[packageName]

    @JvmStatic
    fun getPackageName(alias: String): String? = swappedMap[alias]

    @JvmStatic
    fun isScopeApp(packageName: String?): Boolean = scopeMap.containsKey(packageName)

    @JvmStatic
    fun getSafeModeConfigKey(packageName: String): String? = safeModeConfigMap[packageName]

    /** 检查应用的安全模式开关，系统设置同时兼容旧键。 */
    @JvmStatic
    fun isPackageInSafeModeConfig(packageName: String): Boolean {
        val key = getSafeModeConfigKey(packageName) ?: return false
        return PrefsBridge.getBoolean(key) ||
            (packageName == "com.android.settings" && PrefsBridge.getBoolean(LEGACY_SETTINGS_KEY))
    }

    /** 清除指定应用的安全模式配置，解除系统设置时一并清理旧键。 */
    @JvmStatic
    fun clearSafeModeConfigByApp(packageName: String) {
        val key = getSafeModeConfigKey(packageName) ?: return
        PrefsBridge.removeByApp(key)
        if (packageName == "com.android.settings") PrefsBridge.removeByApp(LEGACY_SETTINGS_KEY)
    }

    /** 在全局解除时清除所有受保护应用的安全模式配置。 */
    @JvmStatic
    fun clearAllSafeModeConfigsByApp() {
        safeModeConfigMap.keys.forEach(::clearSafeModeConfigByApp)
    }

    @JvmStatic
    fun getCrashingAliases(): Set<String> {
        val prop = PropUtils.getProp(PROP_SAFE_MODE, "")
        if (prop.isEmpty()) return emptySet()

        return prop.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    @JvmStatic
    fun isPackageInSafeModeProp(packageName: String): Boolean {
        val alias = getAlias(packageName) ?: return false
        return getCrashingAliases().contains(alias)
    }

    /**
     * 获取当前处于 Crash 状态的应用包名列表 (从属性读取)
     */
    @JvmStatic
    fun getCrashingPackages(): List<String> {
        return getCrashingAliases().mapNotNull { alias ->
            swappedMap[alias]
        }
    }
}
