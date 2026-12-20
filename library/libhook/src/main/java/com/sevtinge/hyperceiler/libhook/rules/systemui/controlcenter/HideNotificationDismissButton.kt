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
package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter

import android.view.View
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setBooleanField

/** Hides the clear-all notifications button in the notification shade. */
object HideNotificationDismissButton : BaseHook() {
    private const val CLASS_DISMISS_CONTROLLER =
        "com.android.systemui.shade.NotificationDismissViewController"
    private const val FIELD_DISMISS_VIEW = "dismissView"
    private const val FIELD_SHOW = "show"
    private const val METHOD_ON_INIT = "onInit"
    private const val METHOD_UPDATE_SHOW = "updateShow"
    private const val METHOD_UPDATE_APPEARANCE = "updateAppearance"
    private const val METHOD_UPDATE_APPEARANCE_MANGLED = "updateAppearance\$1"
    private const val METHOD_PERFORM_ANIM_COMPLETE = "performAnimComplete"

    override fun init() {
        val controllerClass = loadClassOrNull(CLASS_DISMISS_CONTROLLER, classLoader)
        if (controllerClass == null) {
            XposedLog.e(TAG, packageName, "Target class not found: $CLASS_DISMISS_CONTROLLER")
            return
        }
        hookAfterLifecycle(controllerClass, METHOD_ON_INIT)
        hookAfterLifecycle(controllerClass, METHOD_UPDATE_SHOW)
        hookAfterLifecycle(controllerClass, METHOD_PERFORM_ANIM_COMPLETE)
        val appearanceMethod = controllerClass.findMethodOrNull { name(METHOD_UPDATE_APPEARANCE_MANGLED) }
            ?: controllerClass.findMethodOrNull { name(METHOD_UPDATE_APPEARANCE) }
        if (appearanceMethod != null) {
            appearanceMethod.createHook {
                before { param ->
                    suppressDismissView(param.thisObject)
                }
            }
        }
    }

    private fun hookAfterLifecycle(controllerClass: Class<*>, methodName: String) {
        val method = controllerClass.findMethodOrNull { name(methodName) } ?: return
        method.createHook {
            after { param -> suppressDismissView(param.thisObject) }
        }
    }

    private fun suppressDismissView(controller: Any) {
        controller.setBooleanField(FIELD_SHOW, false)
        val view = controller.getObjectFieldOrNullAs<View>(FIELD_DISMISS_VIEW) ?: return
        view.visibility = View.GONE
        view.alpha = 0f
        view.isClickable = false
    }
}
