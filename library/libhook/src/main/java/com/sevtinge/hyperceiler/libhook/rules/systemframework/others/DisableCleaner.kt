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

import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHooks

object DisableCleaner : BaseHook() {
    override fun init() {
        // The Android 17 implementation now lives under am.psc. Its third
        // updateAndTrimProcessLSP argument is a long uptime, not a process limit.
        // Leave timestamps, shell commands, and CPU pressure notifications intact.
        val adjuster = findClassIfExists("com.android.server.am.psc.OomAdjuster")
            ?: findClassIfExists("com.android.server.am.OomAdjuster")
        adjuster?.declaredMethods?.filter {
            it.name == "shouldKillExcessiveProcesses" && it.returnType == Boolean::class.javaPrimitiveType &&
                it.parameterTypes.contentEquals(arrayOf(Long::class.javaPrimitiveType))
        }?.createBeforeHooks { it.result = false }

        // Each optional OEM class can disappear independently between ROM revisions.
        fun skipVoid(owner: String, vararg names: String) {
            val methods = findClassIfExists(owner)?.declaredMethods?.filter {
                it.name in names && it.returnType == Void.TYPE
            } ?: return
            if (methods.isNotEmpty()) methods.createBeforeHooks { it.result = null }
        }
        skipVoid("com.android.server.am.ActivityManagerService", "checkExcessivePowerUsage")
        skipVoid("com.miui.cameraopt.booster.CameraBooster", "boostCameraByThreshold", "boostCameraIfNeeded")
        skipVoid("com.android.server.am.CameraBooster", "boostCameraIfNeeded")
        skipVoid("com.android.server.am.PhantomProcessList", "trimPhantomProcessesIfNecessary")
        skipVoid("com.android.server.am.ProcessMemoryCleaner", "checkBackgroundProcCompact")
        skipVoid("com.android.server.am.ProcessPowerCleaner", "handleAutoLockOff")
        skipVoid("com.android.server.wm.RecentTasks", "trimInactiveRecentTasks")
        skipVoid("com.miui.cameraopt.adapter.ProcessManagerAdapter", "killApplication")
    }
}
