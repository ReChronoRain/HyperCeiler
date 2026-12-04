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

import android.view.View
import android.view.ViewGroup
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.appbase.mihome.HomeBaseHookNew
import com.sevtinge.hyperceiler.libhook.appbase.mihome.Version
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px
import io.github.lingqiqi5211.ezhooktool.core.findAllConstructors
import io.github.lingqiqi5211.ezhooktool.core.findAllMethods
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHooks
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHooks
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setIntField

object RecentResource : HomeBaseHookNew() {

    val sRoundedCorner by lazy {
        PrefsBridge.getInt("task_view_corners", 20)
    }

    @Version(isPad = false, min = 600000000)
    private fun isNewHomeHook() {
        // thank nakixii
        findClass("com.miui.home.recents.util.WindowCornerRadiusUtil")
            .findAllMethods { name("setWindowRadius") }
            .createAfterHooks {
                it.thisObject.setIntField("sTaskViewCornerRadius", sRoundedCorner)
            }

        hookHeaderHeightIfNeeded()
    }

    @Version(isPad = true, min = 450000000)
    private fun isNewHomeHookPad() {
        // thank nakixii
        findClass("com.miui.home.recents.util.WindowCornerRadiusUtil")
            .findAllMethods { name("setWindowRadius") }
            .createAfterHooks {
                it.thisObject.setIntField("sTaskViewCornerRadius", sRoundedCorner)
            }

        hookHeaderHeightIfNeeded()
    }

    override fun initBase() {
        findClass("com.miui.home.recents.util.WindowCornerRadiusUtil")
            .findMethod {
                name("getTaskViewCornerRadius")
            }.createBeforeHook {
                it.result = sRoundedCorner
            }

        hookHeaderHeightIfNeeded()
    }

    private fun hookHeaderHeightIfNeeded() {
        val headerHeightDp = PrefsBridge.getInt("task_view_header_height", 40)
        if (headerHeightDp <= 0 || headerHeightDp == 40) {
            return
        }

        findClassIfExists("com.miui.home.recents.views.TaskStackLayoutAlgorithm")
            ?.findAllMethods { name("reloadRecentsTaskViewHeaderHeight") }
            ?.createAfterHooks {
                it.thisObject.setIntField("mRecentsTaskViewHeaderHeight", dp2px(headerHeightDp))
            }

        findClassIfExists("com.miui.home.recents.views.TaskViewHeader")?.let { headerCls ->
            headerCls.findAllConstructors().createAfterHooks {
                it.thisObject.setIntField("mHeaderBarHeight", dp2px(headerHeightDp))
            }
            headerCls.findAllMethods { name("onFinishInflate") }.createAfterHooks {
                val view = it.thisObject as? View ?: return@createAfterHooks
                val lp = view.layoutParams
                if (lp != null) {
                    val targetPx = dp2px(headerHeightDp)
                    if (lp.height != targetPx) {
                        lp.height = targetPx
                        view.layoutParams = lp
                    }
                }
            }
            headerCls.findAllMethods { name("setLayoutParams"); parameterTypes(ViewGroup.LayoutParams::class.java) }
                .createBeforeHooks {
                    val lp = it.args[0] as? ViewGroup.LayoutParams ?: return@createBeforeHooks
                    if (lp.height > 0) {
                        lp.height = dp2px(headerHeightDp)
                    }
                }
        }

        findClassIfExists("com.miui.home.recents.views.TaskViewThumbnail")
            ?.findAllMethods { name("getTaskViewHeaderHeight") }
            ?.createBeforeHooks {
                it.result = dp2px(headerHeightDp).toFloat()
            }
    }
}