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

import android.view.KeyEvent
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findAllMethods
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHooks
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getBooleanFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.java.Deoptimizers
import java.lang.reflect.Method

object DisableAltTab : BaseHook() {
    private const val TYPE_INTERCEPT_MIUI_AND_AOSP = 1
    private const val SHIFT_MASK =
        KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON or KeyEvent.META_SHIFT_RIGHT_ON

    override fun init() {
        findClassIfExists("com.android.server.policy.BaseMiuiPhoneWindowManager")?.let { basePwm ->
            deoptimizeByNames(
                basePwm,
                "interceptKeyBeforeDispatching",
                "interceptKeyBeforeQueueingInternal"
            )
            basePwm.findAllMethods {
                name("handleAltTab")
                notAbstract()
            }.createBeforeHooks { param ->
                param.result = null
            }
        }

        findClassIfExists("com.android.server.policy.MiuiKeyInterceptExtend")?.let { interceptExtend ->
            interceptExtend.findAllMethods {
                name("getKeyInterceptTypeBeforeQueueing")
                notAbstract()
            }.createBeforeHooks { param ->
                val event = param.args.firstOrNull() as? KeyEvent
                if (isAltTabEvent(event) && isScreenOn(param.thisObject)) {
                    param.result = TYPE_INTERCEPT_MIUI_AND_AOSP
                }
            }
            interceptExtend.findAllMethods {
                name("getKeyInterceptTypeBeforeDispatching")
                notAbstract()
            }.createBeforeHooks { param ->
                val event = param.args.firstOrNull() as? KeyEvent
                if (isAltTabEvent(event)) {
                    param.result = TYPE_INTERCEPT_MIUI_AND_AOSP
                }
            }
            interceptExtend.findAllMethods {
                name("shouldSkipForFocusedApp")
                notAbstract()
            }.createBeforeHooks { param ->
                val event = param.args.firstOrNull() as? KeyEvent
                if (isAltTabEvent(event)) {
                    param.result = true
                }
            }
        }

        findClassIfExists("com.android.server.input.InputManagerServiceStubImpl")?.let { imsStub ->
            deoptimizeByNames(imsStub, "shouldSkipShortcutForFocusedApp")
        }

        findClassIfExists("com.android.server.input.KeyboardCombinationManagerStubImpl")?.let { comboStub ->
            comboStub.findAllMethods {
                name("interceptKey")
                notAbstract()
            }.createBeforeHooks { param ->
                val event = param.args.firstOrNull() as? KeyEvent
                if (isAltTabEvent(event)) {
                    param.result = false
                }
            }
        }

        findClassIfExists("com.android.server.input.KeyGestureController")?.let { keyGestureController ->
            keyGestureController.findAllMethods {
                name("interceptKeyBeforeDispatching")
                notAbstract()
            }.createBeforeHooks { param ->
                val event = param.args.getOrNull(1) as? KeyEvent
                if (isAltTabEvent(event)) {
                    param.result = 0L
                }
            }
            keyGestureController.findAllMethods {
                name("interceptKeyBeforeQueueing")
                notAbstract()
            }.createBeforeHooks { param ->
                val event = param.args.firstOrNull() as? KeyEvent
                if (isAltTabEvent(event)) {
                    param.result = false
                }
            }
            keyGestureController.findAllMethods {
                name("interceptUnhandledKey")
                notAbstract()
            }.createBeforeHooks { param ->
                val event = param.args.firstOrNull() as? KeyEvent
                if (isAltTabEvent(event)) {
                    param.result = false
                }
            }
        }
    }

    private fun isAltTabEvent(event: KeyEvent?): Boolean {
        if (event == null || event.keyCode != KeyEvent.KEYCODE_TAB) return false
        val shiftlessModifiers = event.modifiers and SHIFT_MASK.inv()
        return KeyEvent.metaStateHasModifiers(shiftlessModifiers, KeyEvent.META_ALT_ON)
    }

    private fun isScreenOn(instance: Any?): Boolean =
        instance?.getBooleanFieldOrNull("mIsScreenOn") ?: true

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
