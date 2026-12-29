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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.beauty

import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object BeautyLightAuto : BaseHook() {
    private var targets = emptyList<Method>()

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        targets = emptyList()
        val face = PrefsBridge.getBoolean("security_center_beauty_face")
        val auto = PrefsBridge.getBoolean("security_center_beauty_light_auto")
        val faceMethod = if (face) resolve(true) else null
        val autoMethod = if (auto) resolve(false) else null
        if (faceMethod != null && faceMethod == autoMethod) return false
        targets = listOfNotNull(faceMethod, autoMethod)
        return targets.isNotEmpty()
    }

    // Both predicates mention taoyao. Only the face predicate reads the camera capability.
    private fun resolve(face: Boolean): Method? {
        val key = if (face) "beautyFaceSettingsV1" else "beautyAutoLightSettingsV1"
        return optionalMemberList<Method>(key) { bridge ->
            bridge.findMethod {
                matcher {
                    paramCount = 0
                    returnType = "boolean"
                    if (face) {
                        usingEqStrings("taoyao", "persist.vendor.vcb.ability")
                    } else {
                        usingEqStrings("taoyao")
                        addUsingField("Landroid/os/Build;->DEVICE:Ljava/lang/String;")
                    }
                    callerMethods {
                        add {
                            declaredClass = "com.miui.gamebooster.beauty.BeautySettingsFragment"
                            name = "onCreatePreferences"
                            paramTypes("android.os.Bundle", "java.lang.String")
                            returnType = "void"
                        }
                    }
                }
            }
        }.singleOrNull()?.takeIf {
            Modifier.isStatic(it.modifiers) && it.parameterCount == 0 &&
                it.returnType == Boolean::class.javaPrimitiveType &&
                (face || it.declaringClass.name.startsWith("com.miui.gamebooster.utils."))
        }
    }

    override fun init() {
        targets.forEach { method -> method.createHook { returnConstant(true) } }
    }
}
