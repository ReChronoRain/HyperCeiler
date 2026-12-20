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
package com.sevtinge.hyperceiler.libhook.rules.systemframework.mipad

import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findAllMethods
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHooks
import io.github.lingqiqi5211.ezhooktool.xposed.java.Deoptimizers
import java.lang.reflect.Method

/** Disables the horizontal three-finger split-screen gesture while keeping vertical gestures. */
object DisableThreeFingerHorizontalSplit : BaseHook() {
    override fun init() {
        val horizontalGestureClass = findClassIfExists(
            "com.miui.server.input.gesture.multifingergesture.gesture.impl.MiuiThreeFingerHorizontalGesture"
        ) ?: return

        findClassIfExists(
            "com.miui.server.input.gesture.multifingergesture.MiuiMultiFingerGestureManager"
        )?.let { managerClass ->
            deoptimizeByNames(
                managerClass,
                "gestureStatusIsReady",
                "gestureStatusIsDetecting",
                "triggerFunction",
                "checkSuccess"
            )
        }

        findClassIfExists(
            "com.miui.server.input.gesture.multifingergesture.MiuiMultiFingerGestureManager\$MiuiSettingsObserver"
        )?.findAllMethods {
            notAbstract()
        }?.forEach(::deoptimizeSafe)

        findClassIfExists(
            "com.miui.server.input.gesture.multifingergesture.gesture.BaseMiuiMultiFingerGesture"
        )?.let { baseGestureClass ->
            baseGestureClass.findAllMethods {
                name("setGestureFunction")
                parameterTypes(String::class.java)
                notAbstract()
            }.createBeforeHooks { param ->
                if (horizontalGestureClass.isInstance(param.thisObject)) {
                    param.args[0] = "none"
                }
            }
            baseGestureClass.findAllMethods {
                name("getGestureFunction")
                notAbstract()
            }.createBeforeHooks { param ->
                if (horizontalGestureClass.isInstance(param.thisObject)) {
                    param.result = "none"
                }
            }
            baseGestureClass.findAllMethods {
                name("preCondition")
                notAbstract()
            }.createBeforeHooks { param ->
                if (horizontalGestureClass.isInstance(param.thisObject)) {
                    param.result = false
                }
            }
        }

        horizontalGestureClass.findAllMethods {
            name("onTouchEvent")
            notAbstract()
        }.createBeforeHooks { param ->
            param.result = null
        }
    }

    private fun deoptimizeByNames(clazz: Class<*>, vararg methodNames: String) {
        val targetNames = methodNames.toSet()
        clazz.findAllMethods {
            filter { name in targetNames }
            notAbstract()
        }.forEach(::deoptimizeSafe)
    }

    private fun deoptimizeSafe(method: Method) {
        runCatching { Deoptimizers.deoptimize(method) }
    }
}
