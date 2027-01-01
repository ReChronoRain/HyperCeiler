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
package com.sevtinge.hyperceiler.libhook.rules.camera

import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.getPackageVersionCode
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object UnlockSuperHighQuality : BaseHook() {
    override fun useDexKit() = true

    // 改动日志 (2026.12.06)：6.5.000100.0（versionCode 650001000）里「是否允许 SUPER(100)」的门槛
    // 已被内联成 instance-of 主题判断，旧的「引用 pref_camera_jpegquality_key 的类再找 boolean 无参方法」
    // 在本 ROM 上 0 命中（栈 UnlockSuperHighQuality.kt:50）。6.5 改走下面的读取器锚点，低版本保持原查询。
    private val is65Camera by lazy {
        getPackageVersionCode(lpparam) in 650000000 until 660000000
    }

    override fun initDexKit(): Boolean {
        if (is65Camera) unlockMethod65 else unlockMethod
        return true
    }
    private val unlockMethod by lazy<Method> {
        requiredMember("SuperHighQuality") {
            it.findMethod {
                matcher {
                    addCaller {
                        declaredClass {
                            usingEqStrings("pref_camera_jpegquality_key")
                        }
                        modifiers = Modifier.STATIC or Modifier.PUBLIC
                        paramCount = 0

                        addInvoke("Landroid/content/res/Resources;->getString(I)Ljava/lang/String;")
                    }

                    paramCount = 0
                    returnType = "boolean"
                }
            }.single()
        }
    }

    // 改动日志 (2026.12.06)：6.5 的 jpeg 质量读取器。结构不变量：类引用 pref_camera_jpegquality_key、
    // public static 无参、返回 j1.q0 枚举（LOW/NORMAL/HIGH/SUPER=100）、调用 Resources.getString(I)，
    // 在本 ROM 上恰 1 命中 Lcom/android/camera/data/data/j;->s()Lj1/q0;。
    private val unlockMethod65 by lazy<Method> {
        requiredMember("SuperHighQuality65") {
            it.findMethod {
                matcher {
                    declaredClass {
                        usingEqStrings("pref_camera_jpegquality_key")
                    }
                    modifiers = Modifier.STATIC or Modifier.PUBLIC
                    paramCount = 0
                    returnType = "j1.q0"

                    addInvoke("Landroid/content/res/Resources;->getString(I)Ljava/lang/String;")
                }
            }.single()
        }
    }

    // SUPER 枚举常量（quality=100）；延迟到首次回调解析，避免 init 阶段提前加载目标类
    private val superQuality by lazy<Enum<*>> {
        unlockMethod65.returnType.enumConstants
            .filterIsInstance<Enum<*>>()
            .first { it.name == "SUPER" }
    }

    override fun init() {
        if (is65Camera) {
            // 读取器会把 SUPER 夹到 HIGH（默认），返回后把 HIGH 抬到 SUPER，恢复“超高照片质量”。
            // 用户显式选择 NORMAL/LOW 时保持原值；本版本设置页已不再展示 Super 选项，故此处等价于强制最高画质。
            unlockMethod65.createHook {
                after { param ->
                    if ((param.result as? Enum<*>)?.name == "HIGH") param.result = superQuality
                }
            }
        } else {
            unlockMethod.createHook {
                returnConstant(true)
            }
        }
    }
}

