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

import android.graphics.RectF
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.core.callStaticMethod
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook

object TaskViewHorizontal : BaseHook() {
    override fun init() {
        val value1 = PrefsBridge.getInt("task_view_horizontal1", 100).toFloat() / 100
        val value2 = PrefsBridge.getInt("task_view_horizontal2", 100).toFloat() / 100
        if (value1 == 1f && value2 == 1f) return

        val algoClass = findClass("com.miui.home.recents.views.TaskStackViewsAlgorithmHorizontal")
        val utilitiesClass = findClass("com.miui.home.recents.util.Utilities")
        val scaleRectMethod = findMethodExactIfExists(
            utilitiesClass,
            "scaleRectAboutCenter",
            RectF::class.java,
            Float::class.javaPrimitiveType
        )?.apply { isAccessible = true }
        val isLandscapeMethod = findMethodExactIfExists(algoClass, "isLandscapeVisually", *emptyArray<Class<*>>())
            ?.apply { isAccessible = true }

        algoClass.findMethod {
            name("scaleTaskView")
            parameterTypes(RectF::class.java)
        }.createAfterHook {
            val isLandscape = if (isLandscapeMethod != null) {
                isLandscapeMethod.invoke(it.thisObject) as Boolean
            } else {
                it.thisObject.callMethod("isLandscapeVisually") as Boolean
            }
            val scale = if (isLandscape) value2 else value1
            if (scaleRectMethod != null) {
                scaleRectMethod.invoke(null, it.args[0], scale)
            } else {
                utilitiesClass.callStaticMethod("scaleRectAboutCenter", it.args[0], scale)
            }
        }
    }
}