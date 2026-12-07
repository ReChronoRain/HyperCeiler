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
package com.sevtinge.hyperceiler.libhook.rules.home.widget

import android.appwidget.AppWidgetProviderInfo
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.callMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.findAllMethods
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHooks


object ResizableWidgets : BaseHook() {
    override fun init() {
        findClass("android.appwidget.AppWidgetHostView")
            .findAllMethods { name("getAppWidgetInfo") }
            .createAfterHooks {
                val widgetInfo = it.result as? AppWidgetProviderInfo ?: return@createAfterHooks
                widgetInfo.resizeMode =
                    AppWidgetProviderInfo.RESIZE_VERTICAL or AppWidgetProviderInfo.RESIZE_HORIZONTAL
                widgetInfo.minHeight = 0
                widgetInfo.minWidth = 0
                widgetInfo.minResizeHeight = 0
                widgetInfo.minResizeWidth = 0
                it.result = widgetInfo
            }

        findClassIfExists("com.miui.home.launcher.LauncherWidgetView")
            ?.findAllMethods { name("supportSizeAdapt") }
            ?.createAfterHooks {
                val widgetInfo = it.thisObject
                    ?.callMethodOrNull("getAppWidgetInfo") as? AppWidgetProviderInfo
                if (widgetInfo != null && widgetInfo.resizeMode != 0) {
                    it.result = true
                }
            }
    }

}
