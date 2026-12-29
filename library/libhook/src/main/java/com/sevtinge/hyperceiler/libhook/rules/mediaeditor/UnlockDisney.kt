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
package com.sevtinge.hyperceiler.libhook.rules.mediaeditor

import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import org.luckypray.dexkit.result.MethodDataList
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object UnlockDisney : BaseHook() {
    override fun useDexKit() = true

    private var menu: Method? = null
    private var bearCheck: Method? = null
    private var princessCheck: Method? = null

    override fun initDexKit(): Boolean {
        val owner = mickey.declaringClass
        // Recent editors build three groups in one menu. Identify the checks
        // by their shared flag owner, independent of obfuscation and DEX order.
        val targets = optionalMemberList<Method>("WatermarkMenuChecksV1") { bridge ->
            val builder = bridge.findMethod {
                matcher {
                    usingEqStrings("disney", "disney_2", "disney_3")
                    paramCount = 2
                    returnType = "java.util.LinkedHashMap"
                }
            }.singleOrNull() ?: return@optionalMemberList MethodDataList()
            val checks = builder.invokes.distinctBy { it.descriptor }.filter { method ->
                method.paramCount == 0 && Modifier.isStatic(method.modifiers) &&
                    method.returnType?.name == "boolean" &&
                    method.usingFields.singleOrNull()?.field?.declaredClass?.name == owner.name
            }
            if (checks.size != 3 || checks.count { it.declaredClass?.name == owner.name } != 2) {
                return@optionalMemberList MethodDataList()
            }
            MethodDataList(listOf(builder) + checks)
        }
        menu = targets.singleOrNull { it.parameterCount == 2 }
        val flags = targets.filter { it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType }
        if (menu != null && flags.size == 3 && mickey in flags) {
            bearCheck = flags.singleOrNull { it.declaringClass == owner && it != mickey }
            princessCheck = flags.singleOrNull { it.declaringClass != owner }
        }
        if (bearCheck == null || princessCheck == null) {
            menu = null
            bearCheck = bear
            princessCheck = null
            princess
        }
        return true
    }

    private val mickey by lazy<Method> {
        requiredMember("UnlockDisneyMickey") {
            it.findMethod {
                matcher {
                    addCaller {
                        usingStrings("magic_recycler_matting_0", "magic_recycler_clear_icon")
                        paramCount = 0
                    }
                    modifiers = Modifier.STATIC
                    returnType = "boolean"
                    paramCount = 0
                }
            }.single()
        }
    }

    private val bear by lazy<Method> {
        requiredMember("UnlockDisneyBear") {
            it.findMethod {
                matcher {
                    declaredClass = mickey.declaringClass.name
                    modifiers = Modifier.STATIC
                    returnType = "boolean"
                    paramCount = 0
                }
            }.last()
        }
    }

    private val princess by lazy<Field> {
        // 2.0 改成了内联，只能拿字段去解析了
        // .field public static final n:Lak/a$i;
        // 里面的 method public final c(Ljava/lang/Object;)Ljava/lang/Object; 返回 true 即可解锁
        requiredMember("UnlockDisneyPrincess") {
            it.findField {
                matcher {
                    declaredClass = mickey.declaringClass.name
                    modifiers = Modifier.STATIC or Modifier.FINAL
                }
            }.last()
        }
    }

    private val isMickey by lazy {
        PrefsBridge.getBoolean("mediaeditor_unlock_mickey_some_func")
    }
    private val isBear by lazy {
        PrefsBridge.getBoolean("mediaeditor_unlock_bear_some_func")
    }
    private val isPrincess by lazy {
        PrefsBridge.getBoolean("mediaeditor_unlock_princess_some_func")
    }

    override fun init() {
        isHook(mickey, isMickey)
        isHook(checkNotNull(bearCheck), isBear)
        val builder = menu
        val check = princessCheck
        if (builder == null || check == null) {
            isHook(princess.type.findMethod { returnType(Object::class.java) }, isPrincess)
            return
        }

        // The same flag is also queried by a provider. Only affect the
        // synchronous watermark menu build on this thread.
        val depth = ThreadLocal<Int>()
        builder.createHook {
            before { depth.set((depth.get() ?: 0) + 1) }
            after {
                val remaining = (depth.get() ?: 1) - 1
                if (remaining == 0) depth.remove() else depth.set(remaining)
            }
        }
        check.createHook {
            before { if (depth.get() != null) it.result = isPrincess }
        }
    }

    private fun isHook(method: Method, bool: Boolean) {
        method.createHook {
            returnConstant(bool)
        }
    }
}

