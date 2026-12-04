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
package com.sevtinge.hyperceiler.libhook.rules.mishare

import android.content.Context
import com.sevtinge.hyperceiler.libhook.R
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object NoAutoTurnOff : BaseHook() {
    @Volatile
    private var toastIdsResolved = false

    @Volatile
    private var autoCloseToastResId = 0

    @Volatile
    private var advertAllOpenToastResId = 0

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        stopAdvertAllMethod
        showToastMethod
        toastMethodNew
        return true
    }
    private val stopAdvertAllMethod by lazy {
        optionalMember("NoAutoTurnOff9N") {
            it.findMethod {
                matcher {
                    usingStrings("stopAdvertAllDelay")
                }
            }.single()
        } as? Method
    }

    private val toastMethodNew by lazy<List<Method>> {
        optionalMemberList("NoAutoTurnOff4N") {
            it.findMethod {
                matcher {
                    declaredClass {
                        usingStrings("MiShareStateMachine")
                    }
                    paramCount = 0
                }
            }
        }
    }

    private val showToastMethod by lazy<Method?> {
        optionalMember("NoAutoTurnOff5") {
            it.findMethod {
                matcher {
                    declaredClass {
                        fieldCount(0)
                        methodCount(2)
                    }
                    returnType = "void"
                    paramTypes = listOf("android.content.Context", "java.lang.CharSequence", "int")
                    modifiers = Modifier.STATIC
                }
            }.singleOrNull()
        }
    }

    override fun init() {

        // 禁用小米互传功能自动关闭部分
        stopAdvertAllMethod?.createHook {
            returnConstant(null)
        }


        // 干掉小米互传十分钟倒计时 Toast（缓存目标资源 ID，避免每次 Context.getString 都做 JNI getResourceName）
        Context::class.java.findMethod {
            name("getString")
            parameterTypes(Int::class.javaPrimitiveType!!)
        }.createBeforeHook {
            val resId = it.args[0] as Int
            if (resId == 0) return@createBeforeHook
            if (!toastIdsResolved) {
                val ctx = it.thisObject as? Context ?: return@createBeforeHook
                if (ctx.packageName == "com.miui.mishare.connectivity") {
                    runCatching {
                        val res = ctx.resources
                        autoCloseToastResId = res.getIdentifier(
                            "toast_auto_close_in_minutes", "string", "com.miui.mishare.connectivity"
                        )
                        advertAllOpenToastResId = res.getIdentifier(
                            "toast_or_desc_advert_all_open", "string", "com.miui.mishare.connectivity"
                        )
                        toastIdsResolved = true
                    }
                }
            }
            if ((autoCloseToastResId != 0 && resId == autoCloseToastResId) ||
                (advertAllOpenToastResId != 0 && resId == advertAllOpenToastResId)
            ) {
                it.result = ""
            }
        }

        showToastMethod?.createHook {
            before { param ->
                if (param.args[1].toString() == "") param.result =
                    null
            }
        }

        if (toastMethodNew.isNotEmpty()) {
            setResReplacement("com.miui.mishare.connectivity", "string", "switch_mode_all", R.string.mishare_hook_switch_mode_all)
        }
    }
}
