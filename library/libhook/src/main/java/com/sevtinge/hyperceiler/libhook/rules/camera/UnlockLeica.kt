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

    // All version gates refer to the same camera package in this process.
    private val cameraVersion by lazy { getPackageVersionCode(lpparam) }
    private val is66Camera get() = cameraVersion in 660000000 until 670000000

    val is60Camera get() = cameraVersion >= 600000000
    val is63Camera get() = cameraVersion >= 630040000
    val is64Camera get() = cameraVersion >= 640000000
    val is67Camera get() = cameraVersion >= 670000000

    private val unlockMethod1 by lazy<Method> {
        requiredMember("uM1") { bridge ->
            // 6.x
            // 6.2 已合并方法，所以改回最初改颜色的方法
            val primary = bridge.findMethod {
                matcher {
                    declaredClass {
                        if (is67Camera) {
                            usingEqStrings("pref_tint_color")
                        } else {
                            usingEqStrings("pref_qc_camera_sharpness_key", "pref_tint_color")
                        }
                    }

                    if (is63Camera && !is64Camera) {
                        // 相机 6.3.005670.0
                        addInvoke("Landroid/content/Context;->getColor(I)I")
                    } else {
                        addInvoke("Landroid/app/Application;->getColor(I)I")
                    }

                    if (!is67Camera) {
                        modifiers = Modifier.STATIC or Modifier.PUBLIC
                    }
                    returnType = "int"
                }
            }
            if (primary.isEmpty() && is66Camera) {
                // Some 6.6 builds use Context for all four tint reads. Match the
                // theme flag by its marker, not the position of the boolean call.
                bridge.findMethod {
                    matcher {
                        declaredClass {
                            usingEqStrings("pref_qc_camera_sharpness_key", "pref_tint_color")
                        }
                        modifiers = Modifier.STATIC or Modifier.PUBLIC
                        paramCount = 0
                        returnType = "int"
                        addInvoke("Landroid/content/Context;->getColor(I)I")
                        addInvoke("Lcom/xiaomi/camera/basic/Global;->getApplication()Landroid/app/Application;")
                    }
                }.single().invokes.single { flag ->
                    flag.paramCount == 0 && flag.returnType?.name == "boolean" &&
                        "NoMadrid" in flag.usingStrings
                }
            } else {
                primary.single().invokes.last { get ->
                    get.returnType?.name == "boolean" && get.paramCount == 0
                }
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

        // Camera 6.6 and 6.7 also call the adjacent boolean from AI scene
        // detection. Keep the legacy lookup only for older camera versions.
        if (cameraVersion < 660000000) {
            val legacyName = unlockMethod3.name.decrementLetters()
            unlockMethod3.declaringClass.findMethod {
                name(legacyName)
            }.createHook {
                XposedLog.d(
                    TAG,
                    packageName,
                    "uM3: ${unlockMethod3.name}, uM3-1: $legacyName"
                )
                returnConstant(true)
            }
        }

        unlockMethod4.createHooks {
            returnConstant(true)
        }
    }

    private fun String.decrementLetters() = this.map { c ->
        if (c.isLetter()) (c.code - 1).toChar() else c
    }.joinToString("")
}

