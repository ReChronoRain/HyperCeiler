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

import android.view.InputDevice
import android.view.KeyEvent
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findAllMethods
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHooks
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHooks
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getBooleanFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.java.Deoptimizers

/** Disables system keyboard shortcut interception on tablets while preserving hardware keys. */
object DisableKeyboardShortcuts : BaseHook() {
    private const val TYPE_INTERCEPT_NULL = 0
    private const val TYPE_INTERCEPT_MIUI_AND_AOSP = 1

    override fun init() {
        hookBasePwm()
        hookInterceptExtend()
        hookKeyGestureController()
        hookShortcutStubs()
    }

    private fun hookBasePwm() {
        findClassIfExists("com.android.server.policy.BaseMiuiPhoneWindowManager")?.let { basePwm ->
            deoptimizeByNames(
                basePwm,
                "interceptKeyBeforeQueueingInternal",
                "interceptKeyBeforeDispatching"
            )
            basePwm.findAllMethods {
                filter { name == "handleMetaKey" || name == "handleAltTab" }
                notAbstract()
            }.createBeforeHooks { param ->
                param.result = null
            }
        }
    }

    private fun hookInterceptExtend() {
        findClassIfExists("com.android.server.policy.MiuiKeyInterceptExtend")?.let { interceptExtend ->
            deoptimizeByNames(interceptExtend, "getKeyInterceptType")
            interceptExtend.findAllMethods {
                name("getKeyboardShortcutEnable")
                notAbstract()
            }.createHooks {
                returnConstant(false)
            }
            interceptExtend.findAllMethods {
                name("getKeyInterceptTypeBeforeQueueing")
                notAbstract()
            }.createBeforeHooks { param ->
                val event = param.args.firstOrNull() as? KeyEvent
                if (event != null) {
                    if (isHardwareControlKey(event.keyCode)) {
                        param.result = TYPE_INTERCEPT_NULL
                    } else if (shouldPassShortcutToApp(event) && isScreenOn(param.thisObject)) {
                        param.result = TYPE_INTERCEPT_MIUI_AND_AOSP
                    }
                }
            }
            interceptExtend.findAllMethods {
                name("getKeyInterceptTypeBeforeDispatching")
                notAbstract()
            }.createBeforeHooks { param ->
                val event = param.args.firstOrNull() as? KeyEvent
                if (event != null) {
                    if (isHardwareControlKey(event.keyCode)) {
                        param.result = TYPE_INTERCEPT_NULL
                    } else if (shouldPassShortcutToApp(event)) {
                        param.result = TYPE_INTERCEPT_MIUI_AND_AOSP
                    }
                }
            }
            interceptExtend.findAllMethods {
                name("shouldSkipForFocusedApp")
                notAbstract()
            }.createBeforeHooks { param ->
                val event = param.args.firstOrNull() as? KeyEvent
                if (shouldPassShortcutToApp(event)) {
                    param.result = true
                }
            }
        }
    }

    private fun hookKeyGestureController() {
        findClassIfExists("com.android.server.input.KeyGestureController")?.let { keyGestureController ->
            keyGestureController.findAllMethods {
                name("interceptKeyBeforeDispatching")
                notAbstract()
            }.createBeforeHooks { param ->
                val event = param.args.getOrNull(1) as? KeyEvent
                if (shouldPassShortcutToApp(event)) {
                    param.result = 0L
                }
            }
            keyGestureController.findAllMethods {
                name("interceptKeyBeforeQueueing")
                notAbstract()
            }.createBeforeHooks { param ->
                val event = param.args.firstOrNull() as? KeyEvent
                if (shouldPassShortcutToApp(event)) {
                    param.result = false
                }
            }
            keyGestureController.findAllMethods {
                name("interceptUnhandledKey")
                notAbstract()
            }.createBeforeHooks { param ->
                val event = param.args.firstOrNull() as? KeyEvent
                if (shouldPassShortcutToApp(event)) {
                    param.result = false
                }
            }
        }
    }

    private fun hookShortcutStubs() {
        findClassIfExists("com.android.server.input.InputManagerServiceStubImpl")?.let { imsStub ->
            deoptimizeByNames(imsStub, "shouldSkipShortcutForFocusedApp")
        }
        findClassIfExists("com.android.server.input.KeyboardCombinationManagerStubImpl")?.let { comboStub ->
            comboStub.findAllMethods {
                name("interceptKey")
                notAbstract()
            }.createHooks {
                returnConstant(false)
            }
        }
        findClassIfExists("com.android.server.policy.PhoneWindowManagerStubImpl")?.let { pwmStub ->
            pwmStub.findAllMethods {
                filter { name == "interceptKeyWithMeta" || name == "triggerModifierShortcut" }
                notAbstract()
            }.createHooks {
                returnConstant(false)
            }
        }
    }

    private fun isHardwareControlKey(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_POWER,
        KeyEvent.KEYCODE_SLEEP,
        KeyEvent.KEYCODE_WAKEUP,
        KeyEvent.KEYCODE_VOLUME_UP,
        KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_VOLUME_MUTE,
        KeyEvent.KEYCODE_MUTE,
        KeyEvent.KEYCODE_BRIGHTNESS_UP,
        KeyEvent.KEYCODE_BRIGHTNESS_DOWN,
        KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_MEDIA_STOP,
        KeyEvent.KEYCODE_MEDIA_NEXT,
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> true
        else -> false
    }

    private fun isPhysicalKeyboardEvent(event: KeyEvent): Boolean {
        if (event.deviceId < 0) return false
        val device = event.device ?: return false
        return device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
    }

    private fun shouldPassShortcutToApp(event: KeyEvent?): Boolean {
        if (event == null || isHardwareControlKey(event.keyCode)) return false
        if (isPhysicalKeyboardEvent(event)) return true
        val isMeta = event.keyCode == KeyEvent.KEYCODE_META_LEFT ||
            event.keyCode == KeyEvent.KEYCODE_META_RIGHT ||
            event.isMetaPressed
        val isAltTab = event.keyCode == KeyEvent.KEYCODE_TAB && event.isAltPressed
        return isMeta || isAltTab
    }

    private fun isScreenOn(instance: Any?): Boolean =
        instance?.getBooleanFieldOrNull("mIsScreenOn") ?: true

    private fun deoptimizeByNames(clazz: Class<*>, vararg methodNames: String) {
        val targetNames = methodNames.toSet()
        clazz.findAllMethods {
            filter { name in targetNames }
            notAbstract()
        }.forEach { method -> runCatching { Deoptimizers.deoptimize(method) } }
    }
}
