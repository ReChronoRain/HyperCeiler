// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.b

import android.view.View
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook

internal object HideBatteryPercentMarkOS4 : BaseHook() {
    override fun init() {
        val owner = loadClass("com.android.systemui.statusbar.views.MiuiBatteryMeterView")
        val mark = runCatching {
            owner.getDeclaredField("mBatteryPercentMarkView").apply { isAccessible = true }
        }.onFailure { debugCallbackError("读取电量百分号控件", it) }.getOrNull() ?: return

        // 样式切换、充电状态和整体刷新都可能重新显示百分号。
        for (method in listOf("onBatteryStyleChanged", "updateChargeAndText", "updateAll")) {
            runCatching {
                val target = if (method == "onBatteryStyleChanged") {
                    owner.getDeclaredMethod(method, Int::class.java)
                } else {
                    owner.getDeclaredMethod(method)
                }
                target.createAfterHook {
                    if (!it.hasThrowable && !it.isSkipped) {
                        val view = mark.get(it.thisObject) as? View
                        if (view != null && view.visibility != View.GONE) view.visibility = View.GONE
                    }
                }
            }.onFailure { debugCallbackError("监听电池刷新 $method", it) }
        }
    }
}
