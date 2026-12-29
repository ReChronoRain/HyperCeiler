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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all

import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook

object HideBatteryIcon : BaseHook() {
    override fun init() {
        val mBatteryMeterViewClass by lazy {
            loadClass("com.android.systemui.statusbar.views.MiuiBatteryMeterView")
        }

        mBatteryMeterViewClass.findMethod { name("onBatteryStyleChanged") }.createHook {
                after { param ->
                    if (PrefsBridge.getBoolean("system_ui_status_bar_battery_icon")) {
                        (param.thisObject.getObjectFieldAs<ImageView>("mBatteryIconView")).visibility =
                            View.GONE

                        if (param.thisObject.getObjectField("mBatteryStyle") == 1) {
                            (param.thisObject.getObjectFieldAs<FrameLayout>("mBatteryDigitalView")).visibility =
                                View.GONE
                        }
                    }
                }
            }

        // 更新路径按名候选：旧 ROM 的 lambda 名 updateAll$1 在三版目标 ROM 中均已不存在，
        // 稳定的结构锚点是 updateAll（三版在位）；都不存在则跳过（只降级）。
        val updateMethod = mBatteryMeterViewClass.findMethodOrNull { name("updateAll$1") }
            ?: mBatteryMeterViewClass.findMethodOrNull { name("updateAll") }
        updateMethod?.createHook {
                after { param ->
                    // 隐藏电池图标
                    if (PrefsBridge.getBoolean("system_ui_status_bar_battery_icon")) {
                        (param.thisObject.getObjectFieldAs<ImageView>("mBatteryIconView")).visibility =
                            View.GONE

                        if (param.thisObject.getObjectField("mBatteryStyle") == 1) {
                            (param.thisObject.getObjectFieldAs<FrameLayout>("mBatteryDigitalView")).visibility =
                                View.GONE
                        }
                    }
                    // 隐藏电池百分号
                    if (PrefsBridge.getBoolean("system_ui_status_bar_battery_percent") ||
                        PrefsBridge.getBoolean("system_ui_status_bar_battery_percent_mark")
                    ) {
                        (param.thisObject.getObjectFieldAs<TextView>("mBatteryPercentMarkView"))?.textSize = 0F
                    }
                    // 隐藏电池内的百分比
                    if (PrefsBridge.getBoolean("system_ui_status_bar_battery_percent")) {
                        (param.thisObject.getObjectFieldAs<TextView>("mBatteryPercentView"))?.textSize = 0F
                        (param.thisObject.getObjectFieldOrNullAs<TextView>("mBatteryTextDigitView"))?.textSize = 0F
                    }
                }
         }

        mBatteryMeterViewClass.findMethod { name("updateChargeAndText") }.createHook {
                after { param ->
                    // 隐藏电池百分号
                    if (PrefsBridge.getBoolean("system_ui_status_bar_battery_percent") ||
                        PrefsBridge.getBoolean("system_ui_status_bar_battery_percent_mark")
                    ) {
                        (param.thisObject.getObjectFieldAs<TextView>("mBatteryPercentMarkView"))?.textSize = 0F
                    }
                    // 隐藏电池内的百分比
                    if (PrefsBridge.getBoolean("system_ui_status_bar_battery_percent")) {
                        (param.thisObject.getObjectFieldAs<TextView>("mBatteryPercentView"))?.textSize = 0F
                        (param.thisObject.getObjectFieldOrNullAs<TextView>("mBatteryTextDigitView"))?.textSize = 0F
                    }

                    // 隐藏电池充电图标
                    if (PrefsBridge.getBoolean("system_ui_status_bar_battery_charging")) {
                        (param.thisObject.getObjectFieldAs<ImageView>("mBatteryChargingView")).visibility =
                            View.GONE
                        // 旧 ROM 专用字段（三版目标 ROM 皆无），在位才改
                        (param.thisObject.getObjectFieldOrNullAs<ImageView>("mBatteryChargingInView"))?.visibility =
                            View.GONE
                    }
                }
            }
    }

}
