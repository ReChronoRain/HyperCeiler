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
package com.sevtinge.hyperceiler.libhook.rules.home.recent

import android.animation.ObjectAnimator
import android.view.MotionEvent
import android.view.View
import com.sevtinge.hyperceiler.libhook.appbase.mihome.HomeBaseHookNew
import com.sevtinge.hyperceiler.libhook.appbase.mihome.Version
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.core.callStaticMethod
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setObjectField
import java.lang.reflect.Field

object RemoveCardAnim : HomeBaseHookNew() {

    private fun resolveField(clazz: Class<*>, name: String): Field? {
        var cur: Class<*>? = clazz
        while (cur != null && cur != Any::class.java) {
            try {
                return cur.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                cur = cur.superclass
            }
        }
        return null
    }

    @Version(isPad = false, min = 600000000)
    private fun initOS3Hook() {
        val deviceConfigs = findClassIfExists("com.miui.home.common.device.DeviceConfigs") ?: return
        hook(deviceConfigs)
    }

    override fun initBase() {
        val deviceConfig = findClassIfExists("com.miui.home.launcher.DeviceConfig") ?: return
        hook(deviceConfig)
    }

    private fun hook(deviceConfigClass: Class<*>) {
        val swipeHelperClass = findClassIfExists("com.miui.home.recents.views.SwipeHelperForRecents")
        if (swipeHelperClass != null) {
            val currViewField = resolveField(swipeHelperClass, "mCurrView")
            swipeHelperClass.findMethodOrNull {
                name("onTouchEvent")
                parameterTypes(MotionEvent::class.java)
            }?.createAfterHook {
                val taskView = (if (currViewField != null) {
                    currViewField.get(it.thisObject)
                } else {
                    it.thisObject.getObjectField("mCurrView")
                }) as? View ?: return@createAfterHook
                taskView.alpha = 1f
                taskView.scaleX = 1f
                taskView.scaleY = 1f
            }
        }

        val horizontalStyleClass = findClassIfExists("com.miui.home.recents.TaskStackViewLayoutStyleHorizontal")
        if (horizontalStyleClass != null) {
            val getScreenHeightMethod = findMethodExactIfExists(deviceConfigClass, "getScreenHeight", *emptyArray<Class<*>>())
                ?.apply { isAccessible = true }
            val dismissMethod = horizontalStyleClass.findMethodOrNull {
                name("createScaleDismissAnimation")
                parameterTypes(View::class.java, Float::class.javaPrimitiveType!!)
            } ?: horizontalStyleClass.findMethodOrNull {
                name("createSwipeAnimation")
                parameterTypes(View::class.java, Float::class.javaPrimitiveType!!)
            }
            dismissMethod?.createHook {
                replace {
                    val view = it.args[0] as View
                    val screenHeight = if (getScreenHeightMethod != null) {
                        getScreenHeightMethod.invoke(null) as Int
                    } else {
                        deviceConfigClass.callStaticMethod("getScreenHeight") as Int
                    }
                    ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, view.translationY, -screenHeight * 1.1484375f).apply {
                        duration = 200
                    }
                }
            }
        }

        val verticalSwipeClass = findClassIfExists("com.miui.home.recents.views.VerticalSwipe")
        if (verticalSwipeClass != null) {
            val getAsScreenHeightMethod = findMethodExactIfExists(verticalSwipeClass, "getAsScreenHeightWhenDismiss", *emptyArray<Class<*>>())?.apply { isAccessible = true }
            val afterFrictionMethod = findMethodExactIfExists(
                verticalSwipeClass,
                "afterFrictionValue",
                Float::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )?.apply { isAccessible = true }
            val taskViewHeightField = resolveField(verticalSwipeClass, "mTaskViewHeight")
            val curScaleField = resolveField(verticalSwipeClass, "mCurScale")
            val curTransYField = resolveField(verticalSwipeClass, "mCurTransY")

            verticalSwipeClass.findMethodOrNull {
                name("calculate")
                parameterTypes(Float::class.javaPrimitiveType!!)
            }?.createAfterHook {
                val f = it.args[0] as Float
                val asScreenHeightWhenDismiss = if (getAsScreenHeightMethod != null) {
                    getAsScreenHeightMethod.invoke(null) as Int
                } else {
                    verticalSwipeClass.callStaticMethod("getAsScreenHeightWhenDismiss") as Int
                }
                if (f / asScreenHeightWhenDismiss >= 0.0f) return@createAfterHook

                val target = it.thisObject
                val mTaskViewHeight = if (taskViewHeightField != null) {
                    taskViewHeightField.getFloat(target)
                } else {
                    target.getObjectField("mTaskViewHeight") as Float
                }
                val mCurScale = if (curScaleField != null) {
                    curScaleField.getFloat(target)
                } else {
                    target.getObjectField("mCurScale") as Float
                }
                val afterFrictionValue = if (afterFrictionMethod != null) {
                    afterFrictionMethod.invoke(target, f, asScreenHeightWhenDismiss) as Float
                } else {
                    target.callMethod("afterFrictionValue", f, asScreenHeightWhenDismiss) as Float
                }
                val newTransY = (mTaskViewHeight / 2.0f + afterFrictionValue * 2f) - (mTaskViewHeight * mCurScale / 2.0f)
                if (curTransYField != null) {
                    curTransYField.setFloat(target, newTransY)
                } else {
                    target.setObjectField("mCurTransY", newTransY)
                }
            }
        }
    }
}