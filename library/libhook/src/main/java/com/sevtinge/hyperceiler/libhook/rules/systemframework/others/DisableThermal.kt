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
package com.sevtinge.hyperceiler.libhook.rules.systemframework.others

import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook

object DisableThermal : BaseHook() {
    /**
     * 改动日志 (2026.12.06)：
     * HyperOS 4.0.8（SDK 37 / services.jar）把 ThermalManagerService 从
     * `com.android.server.power` 移到了 `com.android.server.power.thermal` 子包；
     * 旧的 3 参入口 `postEventListener(Temperature, IThermalEventListener, Integer)V`
     * 也不在了，只剩 private 的 `postEventListenerLocked(...)` /
     * `postEventListenerCurrentTemperaturesLocked(...)`（同为 void）。
     * 旧实现直接 `findClass(旧包名)`，在 OS4.0.8 上抛
     * `ClassNotFoundError: Class not found: com.android.server.power.ThermalManagerService`，
     * 整条规则失败（设备日志 2026-12-06 00:23 system[DisableThermal]: Hook Failed）。
     * 这里按“新包名 → 旧包名”探测，再按方法名前缀命中所有 `postEventListener*`
     * 分发入口，before 置空结果 = 不再向监听者分发温度事件，等价于旧版屏蔽
     * `postEventListener` 的效果（ThermalService 自身的状态机不变）。
     */
    private val thermalManagerClasses = listOf(
        "com.android.server.power.thermal.ThermalManagerService", // OS4.0.8+
        "com.android.server.power.ThermalManagerService", // OS3 / OS4 早期
    )

    override fun init() {
        val clazz = thermalManagerClasses.firstNotNullOfOrNull { findClassIfExists(it) }
        if (clazz == null) {
            XposedLog.w(TAG, getPackageName(), "ThermalManagerService not found; the ROM may have removed thermal event dispatch")
            return
        }
        val dispatchers = clazz.declaredMethods.filter { it.name.startsWith("postEventListener") }
        if (dispatchers.isEmpty()) {
            XposedLog.w(TAG, getPackageName(), "ThermalManagerService#postEventListener* not found")
            return
        }
        dispatchers.forEach { method ->
            hookMethod(method, object : IMethodHook {
                override fun before(param: HookParam) {
                    param.result = null
                }
            })
        }
    }
}
