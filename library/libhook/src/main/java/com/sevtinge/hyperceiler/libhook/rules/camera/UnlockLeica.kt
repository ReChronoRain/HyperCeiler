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

import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.getPackageVersionCode
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHooks
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object UnlockLeica : BaseHook() {
    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        if (is60Camera) {
            unlockMethod1
        } else {
            unlockMethod2
        }
        unlockMethod3
        unlockMethod4
        return true
    }

    // 这破玩意写了十几个小时，得出的结论是，跨一个大版本就需要改一下特征点
    // 手上只有 5.3 和 6.1 两个版本，其他版本我不保证能解锁
    // 目前兼容到 6.7 版本
    // 2025.5.1 ~ 2026.12.5
    val is60Camera by lazy {
        getPackageVersionCode(lpparam) >= 600000000
    }
    val is63Camera by lazy {
        getPackageVersionCode(lpparam) >= 630040000
    }
    val is64Camera by lazy {
        // 主包表示无法理解米米的行为，6.4 相机的内容和 6.2 一致，除了 CloudWatermark 这个云控内容
        getPackageVersionCode(lpparam) >= 640000000
    }
    val is67Camera by lazy {
        getPackageVersionCode(lpparam) >= 670000000
    }
    // 改动日志 (2026.12.06)：6.5.000100.0（versionCode 650001000）的 tint 取色器改调
    // Context.getColor(I)I，整个 APK 内 Application.getColor(I)I 调用点为 0，导致 uM1 旧指纹 0 命中；
    // 6.4 及以下和 6.7 仍是 Application 版（上游 6.7 分支可证），因此只对 6.5 单独放行，避免动到已适配的段。
    val is65Camera by lazy {
        getPackageVersionCode(lpparam) in 650000000 until 660000000
    }

    private val unlockMethod1 by lazy<Method> {
        requiredMember("uM1") {
            // 6.x
            // 6.2 已合并方法，所以改回最初改颜色的方法
            it.findMethod {
                matcher {
                    declaredClass {
                        if (is67Camera) {
                            usingEqStrings("pref_tint_color")
                        } else {
                            usingEqStrings("pref_qc_camera_sharpness_key", "pref_tint_color")
                        }
                    }

                    // 改动日志 (2026.12.06)：6.5 与 6.3.005670.0 一样用 Context.getColor(I)I，
                    // 新指纹在本 ROM 上恰 1 命中 Lcom/android/camera/data/data/v;->y()I。
                    if ((is63Camera && !is64Camera && !is67Camera) || is65Camera) {
                        // 相机 6.3.005670.0 / 6.5.000100.0
                        addInvoke("Landroid/content/Context;->getColor(I)I")
                    } else {
                        addInvoke("Landroid/app/Application;->getColor(I)I")
                    }

                    if (!is67Camera) {
                        modifiers = Modifier.STATIC or Modifier.PUBLIC
                    }
                    returnType = "int"
                }
                // 因为不知道为什么 DexKit 用 addCaller 筛不出 boolean E6.d.k1() 这种没有 modifiers 的方法，就只能这么写了
            }.single().invokes.last { get ->
                get.returnType?.name == "boolean" && get.paramCount == 0
            }
        }
    }

    private val unlockMethod2 by lazy<Method> {
        requiredMember("uM2") {
            // 5.x
            it.findMethod {
                matcher {
                    addCaller {
                        addCaller {
                            declaredClass {
                                usingStrings("themeCustomize")
                            }

                            modifiers = Modifier.STATIC
                            paramCount = 1
                            returnType = "void"
                        }
                        returnType = "boolean"
                    }
                    returnType = "int"
                }
            }.last()
        }
    }

    private val unlockMethod3 by lazy<Method> {
        requiredMember("uM3") {
            if (is60Camera) {
                // 6.x
                it.findMethod {
                    matcher {
                        addCaller {
                            addAnnotation {
                                elementCount(3)
                                usingStrings("!isSupportThemeCV")
                            }

                            returnType = "java.util.List"
                        }

                        returnType = "boolean"
                        paramCount = 0
                    }
                }.single()
            } else {
                // 5.x
                it.findMethod {
                    matcher {
                        addCaller {
                            addCaller {
                                addCaller {
                                    declaredClass {
                                        usingStrings("themeCustomize")
                                    }

                                    modifiers = Modifier.STATIC
                                    paramCount = 1
                                    returnType = "void"
                                }
                                returnType = "boolean"
                            }
                            returnType = "boolean"
                        }
                    }
                }.single()
            }
        }
    }

    private val unlockMethod4 by lazy<List<Method>> {
        // 你家最缺德的 ku 就要查重写方法了
        requiredMemberList("uML4") {
            it.findMethod {
                matcher {
                    name = unlockMethod3.name
                    returnType = "boolean"
                    paramCount = 0

                    declaredClass {
                       anyOf {
                         add { superClass = unlockMethod3.declaringClass.name }
                         add { superClass { superClass = unlockMethod3.declaringClass.name } }
                         add { superClass { superClass { superClass = unlockMethod3.declaringClass.name } } }
                      }
                   }
                }
            }
        }
    }

    override fun init() {
        if (is60Camera) {
            unlockMethod1.createHook {
                returnConstant(true)
            }
        } else {
            unlockMethod2.createHook {
                returnConstant(0)
            }
        }

        unlockMethod3.createHook {
            returnConstant(true)
        }

        unlockMethod3.declaringClass.findMethod {
            name(unlockMethod3.name.decrementLetters())
        }.createHook {
            XposedLog.d(
                TAG,
                packageName,
                "uM3: ${unlockMethod3.name}, uM3-1: ${unlockMethod3.name.decrementLetters()}"
            )
            returnConstant(true)
        }

        unlockMethod4.createHooks {
            returnConstant(true)
        }
    }

    private fun String.decrementLetters() = this.map { c ->
        if (c.isLetter()) (c.code - 1).toChar() else c
    }.joinToString("")
}

