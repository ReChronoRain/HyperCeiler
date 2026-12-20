/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar

import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import org.luckypray.dexkit.query.FindField
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.query.matchers.ClassMatcher
import org.luckypray.dexkit.query.matchers.FieldMatcher
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Prevents the global sidebar handle from entering drag mode on long press. */
object FixSidebarPosition : BaseHook() {
    private const val SIDEBAR_TOUCH_TAG = "SidebarTouchListener"

    override fun useDexKit() = true

    private var longClickMethod: Method? = null
    private var requestRedirectMethod: Method? = null
    private var motionIdField: Field? = null

    override fun initDexKit(): Boolean {
        val targetLongClick = optionalMember<Method>("SidebarLongClick") {
            it.findMethod {
                matcher {
                    declaredClass {
                        addUsingString(SIDEBAR_TOUCH_TAG, StringMatchType.Equals)
                    }
                    returnType = "void"
                    paramCount = 0
                    addUsingString("onLongClick", StringMatchType.Equals)
                    addUsingString("requestRedirect mID: ", StringMatchType.Equals)
                }
            }.singleOrNull()
        }
        longClickMethod = targetLongClick
        requestRedirectMethod = optionalMember("SidebarRequestRedirect") {
            it.findMethod {
                matcher {
                    declaredClass {
                        addUsingString("MiuiInputMangerUtils", StringMatchType.Equals)
                        addUsingString("miui.hardware.input.MiuiInputManager", StringMatchType.Equals)
                    }
                    modifiers = Modifier.STATIC
                    returnType = "void"
                    paramTypes = listOf("int")
                }
            }.singleOrNull()
        }
        if (targetLongClick != null) {
            motionIdField = optionalMember("SidebarMotionId") { bridge ->
                bridge.findField(
                    FindField.create().matcher(
                        FieldMatcher.create()
                            .declaredClass(ClassMatcher.create().usingStrings(SIDEBAR_TOUCH_TAG))
                            .type(Int::class.java)
                            .addReadMethod(MethodMatcher.create().name(targetLongClick.name))
                    )
                ).singleOrNull()
            }
        }
        return true
    }

    override fun init() {
        longClickMethod?.createBeforeHook { param ->
            redirectTouch(param.thisObject)
            param.result = null
        }
    }

    private fun redirectTouch(target: Any?) {
        val redirect = requestRedirectMethod ?: return
        val idField = motionIdField ?: return
        if (target == null) return
        runCatching {
            val motionId = getIntField(target, idField.name)
            redirect.invoke(null, motionId)
        }
    }
}
