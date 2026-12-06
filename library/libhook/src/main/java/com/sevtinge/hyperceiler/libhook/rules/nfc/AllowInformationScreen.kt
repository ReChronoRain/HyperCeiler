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
package com.sevtinge.hyperceiler.libhook.rules.nfc

import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findAllMethods
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook

class AllowInformationScreen : BaseHook() {
    companion object {
        private const val SCREEN_STATE_OFF_UNLOCKED = 1
        private const val SCREEN_STATE_OFF_LOCKED = 2
        private const val SCREEN_STATE_ON_LOCKED = 4
        private const val SCREEN_STATE_ON_UNLOCKED = 8
    }

    private fun shouldRewriteScreenState(state: Int): Boolean {
        return state == SCREEN_STATE_OFF_UNLOCKED ||
            state == SCREEN_STATE_OFF_LOCKED ||
            state == SCREEN_STATE_ON_LOCKED
    }

    private fun resolveStaticIntField(clazz: Class<*>, fieldName: String): Int? {
        var current: Class<*>? = clazz
        while (current != null) {
            try {
                val field = current.getDeclaredField(fieldName)
                field.isAccessible = true
                return field.getInt(null)
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            } catch (_: Throwable) {
                return null
            }
        }
        return null
    }

    override fun init() {
        var hookCount = 0

        // 1. 统一拦截 ScreenStateHelper.checkScreenState* 返回值，兼容 Android 14~17 / HyperOS 2~4
        findClassIfExists("com.android.nfc.ScreenStateHelper")?.let { helperCls ->
            runCatching {
                helperCls.findAllMethods {
                    name("checkScreenState")
                }.filter {
                    it.returnType == Int::class.javaPrimitiveType
                }.forEach { method ->
                    method.createAfterHook { param ->
                        val state = param.result as? Int ?: return@createAfterHook
                        if (shouldRewriteScreenState(state)) {
                            param.result = SCREEN_STATE_ON_UNLOCKED
                        }
                    }
                    hookCount++
                }
                helperCls.findAllMethods {
                    name("checkScreenStateProvisioned")
                }.filter {
                    it.returnType == Int::class.javaPrimitiveType
                }.forEach { method ->
                    method.createAfterHook { param ->
                        val state = param.result as? Int ?: return@createAfterHook
                        if (shouldRewriteScreenState(state)) {
                            param.result = SCREEN_STATE_ON_UNLOCKED
                        }
                    }
                    hookCount++
                }
            }.onFailure {
                XposedLog.w(TAG, lpparam.packageName, "Hook ScreenStateHelper failed: ${it.message}")
            }
        }

        // 2. 拦截 NfcService.sendMessage(MSG_APPLY_SCREEN_STATE, state) 与 applyScreenState(state, ...)
        // 仅在 what == MSG_APPLY_SCREEN_STATE 时改写，避免误改其他消息参数导致 NFC 服务异常
        findClassIfExists("com.android.nfc.NfcService")?.let { nfcServiceCls ->
            val msgApplyScreenState = resolveStaticIntField(nfcServiceCls, "MSG_APPLY_SCREEN_STATE")
            if (msgApplyScreenState != null) {
                runCatching {
                    nfcServiceCls.findAllMethods {
                        name("sendMessage")
                    }.filter {
                        it.parameterCount == 2 && it.parameterTypes[0] == Int::class.javaPrimitiveType
                    }.forEach { method ->
                        method.createBeforeHook { param ->
                            val what = param.args[0] as? Int ?: return@createBeforeHook
                            if (what != msgApplyScreenState) return@createBeforeHook
                            val state = param.args[1] as? Int ?: return@createBeforeHook
                            if (shouldRewriteScreenState(state)) {
                                param.args[1] = SCREEN_STATE_ON_UNLOCKED
                            }
                        }
                        hookCount++
                    }
                }.onFailure {
                    XposedLog.w(TAG, lpparam.packageName, "Hook NfcService.sendMessage failed: ${it.message}")
                }
            }

            runCatching {
                nfcServiceCls.findAllMethods {
                    name("applyScreenState")
                }.filter {
                    it.parameterCount >= 1 && it.parameterTypes[0] == Int::class.javaPrimitiveType
                }.forEach { method ->
                    method.createBeforeHook { param ->
                        val state = param.args[0] as? Int ?: return@createBeforeHook
                        if (shouldRewriteScreenState(state)) {
                            param.args[0] = SCREEN_STATE_ON_UNLOCKED
                        }
                    }
                    hookCount++
                }
            }.onFailure {
                XposedLog.w(TAG, lpparam.packageName, "Hook NfcService.applyScreenState failed: ${it.message}")
            }
        }

        // 3. 兜底拦截 NativeNfcManager.doSetScreenState(state, ...)，确保下发到 HAL 的电源子状态保持亮屏解锁
        findClassIfExists("com.android.nfc.dhimpl.NativeNfcManager")?.let { nativeMgrCls ->
            runCatching {
                nativeMgrCls.findAllMethods {
                    name("doSetScreenState")
                }.filter {
                    it.parameterCount >= 1 && it.parameterTypes[0] == Int::class.javaPrimitiveType
                }.forEach { method ->
                    method.createBeforeHook { param ->
                        val state = param.args[0] as? Int ?: return@createBeforeHook
                        if (shouldRewriteScreenState(state)) {
                            param.args[0] = SCREEN_STATE_ON_UNLOCKED
                        }
                    }
                    hookCount++
                }
            }.onFailure {
                XposedLog.w(TAG, lpparam.packageName, "Hook NativeNfcManager.doSetScreenState failed: ${it.message}")
            }
        }

        if (hookCount == 0) {
            XposedLog.w(TAG, lpparam.packageName, "No NFC screen-state hook targets found")
        }
    }
}
