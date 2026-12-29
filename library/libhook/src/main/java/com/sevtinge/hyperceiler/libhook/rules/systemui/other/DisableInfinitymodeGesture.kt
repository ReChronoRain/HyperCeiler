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
package com.sevtinge.hyperceiler.libhook.rules.systemui.other

import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook


object DisableInfinitymodeGesture : BaseHook() {
    override fun init() {
        // 两个分支的宿主均为版本特定类（MiuiInfinityModeStatus 仅 OS3 在位；
        // MiuiInfinityModeSizesPolicy 三版皆无）—— 宿主不存在时跳过，不中断。
        if (isMoreAndroidVersion(36)) {
            loadClassOrNull("com.android.wm.shell.multitasking.stubs.infinitymode.MiuiInfinityModeStatus", lpparam.classLoader)
                ?.findMethod { name("isEnabled") }
                ?.createHook {
                    returnConstant(false)
                }
        } else {
            loadClassOrNull("com.android.wm.shell.multitasking.miuiinfinitymode.MiuiInfinityModeSizesPolicy", lpparam.classLoader)
                ?.findMethod { name("isForbiddenWindow") }
                ?.createHook {
                    returnConstant(true)
                }
        }
    }
}
