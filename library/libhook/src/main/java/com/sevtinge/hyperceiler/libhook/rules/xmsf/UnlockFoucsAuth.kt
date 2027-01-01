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
package com.sevtinge.hyperceiler.libhook.rules.xmsf

import android.os.Bundle
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Bypasses Xiaomi XMSF auth error reporting by returning a success bundle.
 */
object UnlockFoucsAuth : BaseHook() {
    private const val AUTH_SESSION_CLASS = "com.xiaomi.xms.auth.AuthSession"
    private const val AUTH_ERROR_CLASS = "com.xiaomi.xms.auth.AuthError"
    private const val BUNDLE_TYPE = "android.os.Bundle"
    private const val CALLBACK_TYPE = "com.xiaomi.xms.auth.IAuthServiceCallback"
    private const val RESULT_CODE = "result_code"
    private const val RESULT_MSG = "result_msg"
    private const val RESULT_AUTH_PARAMS = "result_auth_params"
    private const val AUTH_SUCCESS_MSG = "Auth is successful"
    private const val ON_AUTH_RESULT = "onAuthResult"

    private lateinit var getAuthError: Method
    private var getAuthSuccess: Method? = null
    private lateinit var getErrorField: Field
    private var authParamsField: Field? = null
    private var callbackField: Field? = null

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        getAuthError = requiredMember("getAuthError") { dexKitBridge ->
            dexKitBridge.findClass {
                matcher { className = AUTH_SESSION_CLASS }
            }.findMethod {
                matcher {
                    modifiers = Modifier.FINAL
                    paramCount = 1
                    returnType = BUNDLE_TYPE
                }
            }.single()
        }
        getAuthSuccess = optionalMember("getAuthSuccess") { dexKitBridge ->
            dexKitBridge.findClass {
                matcher { className = AUTH_SESSION_CLASS }
            }.findMethod {
                matcher {
                    modifiers = Modifier.FINAL
                    paramCount = 0
                    returnType = BUNDLE_TYPE
                }
            }.singleOrNull()
        }
        getErrorField = requiredMember("getErrorField") { dexKitBridge ->
            dexKitBridge.findClass {
                matcher { className = AUTH_ERROR_CLASS }
            }.findField {
                matcher { type = "int" }
            }.single()
        }
        if (getAuthSuccess == null) {
            authParamsField = requiredMember("authParamsField") { dexKitBridge ->
                dexKitBridge.findClass {
                    matcher { className = AUTH_SESSION_CLASS }
                }.findField {
                    matcher { type = BUNDLE_TYPE }
                }.single()
            }
            callbackField = requiredMember("callbackField") { dexKitBridge ->
                dexKitBridge.findClass {
                    matcher { className = AUTH_SESSION_CLASS }
                }.findField {
                    matcher { type = CALLBACK_TYPE }
                }.single()
            }
        }
        return true
    }

    private fun buildSuccessBundle(session: Any): Bundle {
        val bundle = Bundle().apply {
            putInt(RESULT_CODE, 0)
            putString(RESULT_MSG, AUTH_SUCCESS_MSG)
            putBundle(RESULT_AUTH_PARAMS, authParamsField?.get(session) as? Bundle)
        }
        callbackField?.get(session)?.callMethod(ON_AUTH_RESULT, bundle)
        return bundle
    }

    override fun init() {
        getAuthError.createBeforeHook { param ->
            val error = param.args[0]
            if (error != null) {
                val errorCode = getErrorField.get(error)
                XposedLog.d(TAG, lpparam.packageName, "发现错误分发: $errorCode，正在拦截并强制返回成功")
                getErrorField.set(error, 0)
                val successMethod = getAuthSuccess
                param.result = if (successMethod != null) {
                    param.thisObject.callMethod(successMethod.name)
                } else {
                    buildSuccessBundle(param.thisObject)
                }
            }
        }
    }
}
