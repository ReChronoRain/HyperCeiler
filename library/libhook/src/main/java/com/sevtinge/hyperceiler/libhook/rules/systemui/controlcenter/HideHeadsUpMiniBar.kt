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
import io.github.lingqiqi5211.ezhooktool.core.callMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs

/** Hides the bottom mini-window handle bar on floating heads-up notifications. */
object HideHeadsUpMiniBar : BaseHook() {
    private const val CLASS_ROW_INJECTOR =
        "com.android.systemui.statusbar.notification.row.ExpandableNotificationRowInjector"
    private const val CLASS_LEGACY_ROW =
        "com.android.systemui.statusbar.notification.row.MiuiExpandableNotificationRow"
    private const val METHOD_UPDATE_MINI_BAR = "updateMiniWindowBar"
    private const val METHOD_GET_MINI_BAR = "getMiniBar"
    private const val FIELD_LEGACY_MINI_BAR = "mMiniWindowBar"

    override fun init() {
        val injectorClass = loadClassOrNull(CLASS_ROW_INJECTOR, classLoader)
        if (injectorClass != null) {
            hookModernMiniBar(injectorClass)
            return
        }
        val legacyClass = loadClassOrNull(CLASS_LEGACY_ROW, classLoader)
        if (legacyClass != null) {
            hookLegacyMiniBar(legacyClass)
            return
        }
        XposedLog.e(TAG, packageName, "Target class not found: $CLASS_ROW_INJECTOR")
    }

    private fun hookModernMiniBar(injectorClass: Class<*>) {
        val method = injectorClass.findMethodOrNull { name(METHOD_UPDATE_MINI_BAR) } ?: return
        method.createHook {
            after { param ->
                val bar = param.thisObject.callMethodOrNull(METHOD_GET_MINI_BAR) as? View
                hideMiniBarView(bar)
            }
        }
    }

    private fun hookLegacyMiniBar(legacyClass: Class<*>) {
        val method = legacyClass.findMethodOrNull { name(METHOD_UPDATE_MINI_BAR) } ?: return
        method.createHook {
            after { param ->
                val bar = param.thisObject.getObjectFieldOrNullAs<View>(FIELD_LEGACY_MINI_BAR)
                hideMiniBarView(bar)
            }
        }
    }

    private fun hideMiniBarView(bar: View?) {
        if (bar == null) {
            return
        }
        bar.visibility = View.INVISIBLE
        bar.alpha = 0f
    }
}
