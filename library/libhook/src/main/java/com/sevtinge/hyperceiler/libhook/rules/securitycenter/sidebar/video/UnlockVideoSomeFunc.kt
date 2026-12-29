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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.video

import android.content.Context
import android.os.Build
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.getHyperOSVersion
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import org.luckypray.dexkit.query.enums.*
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.result.MethodDataList
import java.lang.reflect.*

object UnlockVideoSomeFunc : BaseHook() {
    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        if (useVideoMenu) return resolveVideoMenu()
        findFrcClass
        findFrc
        findTat
        findFrcOrdered
        return true
    }

    private val useVideoMenu get() = Build.VERSION.SDK_INT >= 37 && getHyperOSVersion().toInt() == 4
    private var videoMenu: Method? = null
    private var displayChecks = emptyList<Method>()

    private fun resolveVideoMenu(): Boolean {
        videoMenu = null
        displayChecks = emptyList()
        if (!resolution && !memc && !enhance) return false
        val methods = optionalMemberList<Method>("VideoMenuDisplayChecksV1") { bridge ->
            val owner = bridge.findClass {
                matcher { addUsingString("ro.vendor.media.video.frc.support", StringMatchType.Equals) }
            }.singleOrNull() ?: return@optionalMemberList MethodDataList()
            val builder = bridge.findMethod {
                matcher {
                    usingEqStrings("video_advanced_settings", "video_dolby", "VBFunctionManager")
                    modifiers = Modifier.STATIC
                    paramCount = 2
                    returnType = "java.util.List"
                }
            }.singleOrNull() ?: return@optionalMemberList MethodDataList()

            fun MethodData.localChecks(signature: String) = invokes.distinctBy { it.descriptor }.filter {
                it.declaredClass?.name == owner.name && Modifier.isStatic(it.modifiers) &&
                    it.descriptor.endsWith(signature)
            }

            // Follow the display calls, not DEX declaration order. AIS is a direct
            // child, FRC and VPP each have a separate no-argument capability helper.
            val checks = builder.localChecks("(Ljava/lang/String;)Z")
            val ais = checks.singleOrNull { flag ->
                flag.localChecks("()Z").any { "debug.config.media.video.ais.support" in it.usingStrings }
            } ?: return@optionalMemberList MethodDataList()
            fun nested(key: String) = checks.singleOrNull { flag ->
                flag.localChecks("()Z").any { helper ->
                    helper.localChecks("()Z").any { key in it.usingStrings }
                }
            }
            val frc = nested("ro.vendor.media.video.frc.support") ?: return@optionalMemberList MethodDataList()
            val vpp = nested("ro.vendor.media.video.vpp.support") ?: return@optionalMemberList MethodDataList()
            MethodDataList(listOf(builder, ais, frc, vpp))
        }
        if (methods.size != 4 || methods.distinct().size != 4) return false
        val (builder, ais, frc, vpp) = methods
        if (!Modifier.isStatic(builder.modifiers) || builder.returnType != List::class.java ||
            builder.parameterCount != 2 || builder.parameterTypes[0] != Context::class.java ||
            !builder.parameterTypes[1].isEnum) return false
        if (methods.drop(1).any {
                it.declaringClass != ais.declaringClass || !Modifier.isStatic(it.modifiers) ||
                    it.returnType != Boolean::class.javaPrimitiveType || it.parameterTypes.singleOrNull() != String::class.java
            }) return false
        videoMenu = builder
        displayChecks = listOfNotNull(ais.takeIf { resolution }, frc.takeIf { memc }, vpp.takeIf { enhance })
        return true
    }

    private fun hookVideoMenu(builder: Method) {
        // The same methods are also called outside the menu (including playback).
        // Limit the preference to synchronous population of this thread's list.
        val depth = ThreadLocal<Int>()
        builder.createHook {
            before { depth.set((depth.get() ?: 0) + 1) }
            after {
                val remaining = (depth.get() ?: 1) - 1
                if (remaining == 0) depth.remove() else depth.set(remaining)
            }
        }
        displayChecks.forEach { check ->
            check.createHook {
                before { if (depth.get() != null) it.result = true }
            }
        }
    }

    private val findFrcClass by lazy<Class<*>> {
        requiredMember("findFrcClass") {
            it.findClass {
                matcher {
                    addUsingString("ro.vendor.media.video.frc.support", StringMatchType.Equals)
                }
            }.single()
        }
    }

    private val findFrc by lazy<List<Method>> {
        requiredMemberList("findFrcA") {
            it.findMethod {
                matcher {
                    declaredClass = findFrcClass.name
                    returnType = "boolean"
                    paramTypes("java.lang.String")
                }
            }
        }
    }

    private val findTat by lazy<Method> {
        requiredMember("findTat") {
            it.findMethod {
                matcher {
                    declaredClass = findFrcClass.name
                    addUsingString("debug.config.media.video.ais.support", StringMatchType.Equals)
                }
            }.single()
        }
    }

    private val findFrcOrdered by lazy<List<Method>> {
        requiredMemberList("findFrcB") {
            it.findMethod {
                matcher {
                    declaredClass = findFrcClass.name
                    returnType = "boolean"
                    paramTypes("java.lang.String")
                }
            }.findMethod {
                matcher {
                    addUsingField {
                        type = "java.util.List"
                    }
                }
            }
        }
    }

    private val memc by lazy {
        // 动态画面补偿
        PrefsBridge.getBoolean("security_center_unlock_memc")
    }
    private val enhance by lazy {
        // 影像轮廓增强
        PrefsBridge.getBoolean("security_center_unlock_enhance_contours")
    }
   private val resolution by lazy {
        // 极清播放
        PrefsBridge.getBoolean("security_center_unlock_s_resolution")
   }

    override fun init() {
        if (useVideoMenu) {
            videoMenu?.let { hookVideoMenu(it) }
            return
        }
        val differentItems = findFrc.subtract(findFrcOrdered.toSet())

        if (memc) {
            differentItems.forEach { methods ->
                XposedLog.d(TAG, lpparam.packageName, "find MeMc Method is $methods")
                hook(methods)
            }
        }

        var counter = 0
        findFrc.forEach { methods ->
            counter++
            if ((resolution || enhance) && counter == 1) {
                XposedLog.d(TAG, lpparam.packageName, "find Tat Method is $findTat")
            }

            if (counter == 1 && resolution) {
                XposedLog.d(TAG, lpparam.packageName, "find SuperResolution Method is $methods")

                hook(methods)
                hook(findTat)
            } else if (counter == 3 && enhance) {
                hook(methods)

                val newChar = findTat.name.toCharArray()
                for (i in newChar.indices) {
                    newChar[i]++
                }
                val newName = String(newChar)
                XposedLog.d(TAG, lpparam.packageName, "find EnhanceContours Method(${methods.declaringClass}) is $newName")
                findTat.declaringClass.declaredMethods.firstOrNull { it.name == newName }?.createHook {
                    returnConstant(true)
                }
            }
        }
    }

    private fun hook(methods: Method) {
        methods.createHook {
            returnConstant(true)
        }
    }
}

