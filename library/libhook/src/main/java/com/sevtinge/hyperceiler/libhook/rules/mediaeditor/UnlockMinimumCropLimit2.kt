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
package com.sevtinge.hyperceiler.libhook.rules.mediaeditor

import android.util.Log
import com.sevtinge.hyperceiler.libhook.BuildConfig
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

object UnlockMinimumCropLimit2 : BaseHook() {
    override fun useDexKit() = true
    private lateinit var minimumCropMethods: List<Method>

    override fun initDexKit(): Boolean {
        minimumCropMethods = requiredMemberList("MinimumCropLimit2") { bridge ->
            bridge.findMethod {
                matcher {
                    returnType = "int"
                    paramCount = 0
                    usingNumbers(0.5f) // 1.8 开始有一个方法去除了 200 这个参数，需要重找
                    modifiers = Modifier.FINAL

                    // 理论上适配 1.7 - 1.8+ 全版本
                    addInvoke("Ljava/lang/Math;->max(II)I")
                }
            }
        }
        return true
    }

    override fun init() {
        minimumCropMethods.forEach { method ->
            if (BuildConfig.DEBUG && minimumCropMethods.size == 1 &&
                method.declaringClass.name.startsWith("com.miui.mediaeditor.photo.crop.obsoletes.Crop\$")) {
                // A successful registration alone cannot show that an actual drag reached this method.
                val seen = AtomicBoolean()
                method.createHook {
                    replace {
                        if (seen.compareAndSet(false, true)) {
                            runCatching { Log.i("HCTargetPath", "CROP LIMIT_USED") }
                        }
                        0
                    }
                }
            } else {
                method.createHook {
                    returnConstant(0)
                }
            }
        }
    }
}
