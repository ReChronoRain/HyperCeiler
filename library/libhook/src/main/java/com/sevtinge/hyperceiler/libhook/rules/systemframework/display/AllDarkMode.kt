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
package com.sevtinge.hyperceiler.libhook.rules.systemframework.display

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Process
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.IS_INTERNATIONAL_BUILD
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion
import com.sevtinge.hyperceiler.libhook.utils.hookapi.LazyClass.clazzMiuiBuild
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.core.findAllMethods
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHooks
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setStaticBooleanField

// from SetoHook by SetoSkins
class AllDarkMode : BaseHook() {
    override fun init() {
        if (IS_INTERNATIONAL_BUILD) return
        val clazzForceDarkAppListManager =
            findClass("com.android.server.ForceDarkAppListManager")

        if (isHyperOSVersion(4f)) {
            hookAppList(clazzForceDarkAppListManager)
            return
        }

        clazzForceDarkAppListManager.findAllMethods { name("getDarkModeAppList") }
            .createHooks {
                before {
                    clazzMiuiBuild.setStaticBooleanField("IS_INTERNATIONAL_BUILD", true)
                }
                after {
                    clazzMiuiBuild.setStaticBooleanField(
                        "IS_INTERNATIONAL_BUILD",
                        IS_INTERNATIONAL_BUILD
                    )
                }
            }

        clazzForceDarkAppListManager.findAllMethods { name("shouldShowInSettings") }
            .createHooks {
                before { param ->
                    val info = param.args[0] as ApplicationInfo?
                    param.result =
                        !(info == null || (
                            info.callMethod("isSystemApp") as Boolean) || info.uid < 10000)
                }
            }
    }

    // OS4 的列表由系统服务缓存，已有配置的应用沿用厂商给出的显示与渲染策略。
    // 只补缺少配置的第三方应用，不在 system_server 中改写全局地区标志。
    private fun hookAppList(manager: Class<*>) {
        val query = manager.getDeclaredMethod(
            "getDarkModeAppList", Long::class.javaPrimitiveType, Int::class.javaPrimitiveType
        )
        val installed = manager.getDeclaredMethod("getInstalledPkgList").apply { isAccessible = true }
        val settings = manager.getDeclaredField("mForceDarkAppSettings").apply { isAccessible = true }
        val defaults = findClass("com.android.server.DarkModeAppSettingsInfo")
        val constructor = defaults.getDeclaredConstructor().apply { isAccessible = true }
        val detail = manager.getDeclaredMethod(
            "getAppInfo", defaults, ApplicationInfo::class.java, Int::class.javaPrimitiveType
        ).apply { isAccessible = true }
        val data = query.returnType
        val read = data.getMethod("getDarkModeAppDetailInfoList")
        val write = data.getMethod("setDarkModeAppDetailInfoList", List::class.java)
        val packageName = detail.returnType.getMethod("getPkgName")

        fun appendMissingApps(service: Any?, result: Any, user: Int) {
            val original = read.invoke(result)
            val configured = settings.get(service)
            if (original !is List<*> || configured !is Map<*, *>) return
            val packages = installed.invoke(service) as? List<*> ?: return

            val names = original.mapTo(HashSet()) { packageName.invoke(it) as String }
            val entries = ArrayList<Any?>(original)
            val fallback = constructor.newInstance()
            for (pkg in packages) {
                val info = (pkg as? PackageInfo)?.applicationInfo ?: continue
                if (!isCandidate(info) || configured.containsKey(info.packageName)
                    || !names.add(info.packageName)) continue
                detail.invoke(service, fallback, info, user)?.let(entries::add)
            }
            if (entries.size != original.size && read.invoke(result) === original) {
                write.invoke(result, entries)
            }
        }

        query.createHook {
            after { param ->
                // 客户端时间戳与服务一致时返回 null，保持系统的缓存命中语义。
                val result = param.result
                val user = param.args[1]
                if (result != null && user is Int) {
                    // 接口不匹配或枚举中断时保留原厂列表。
                    runCatching { appendMissingApps(param.thisObject, result, user) }
                }
            }
        }
    }

    private fun isCandidate(info: ApplicationInfo): Boolean =
        info.uid >= Process.FIRST_APPLICATION_UID && info.flags and ApplicationInfo.FLAG_SYSTEM == 0 &&
            info.enabled && info.metaData?.getBoolean("force_dark_google") != true
}
