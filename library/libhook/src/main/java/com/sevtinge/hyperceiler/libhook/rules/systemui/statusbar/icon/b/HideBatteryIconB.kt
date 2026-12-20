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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.b

import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setBooleanField

/** Hides status bar battery icon, percentage text, percent mark, and charging indicators on OS3+. */
object HideBatteryIconB : BaseHook() {
    private const val PREF_HIDE_ICON = "system_ui_status_bar_battery_icon"
    private const val PREF_HIDE_PERCENT = "system_ui_status_bar_battery_percent"
    private const val PREF_HIDE_PERCENT_MARK = "system_ui_status_bar_battery_percent_mark"
    private const val PREF_HIDE_CHARGING = "system_ui_status_bar_battery_charging"
    private const val TAG_CHARGING_VIEW = "battery_charging_view"
    private const val VIEW_BATTERY_CHARGING = "mBatteryChargingView"

    override fun init() {
        val batteryMeterViewClass =
            loadClass("com.android.systemui.statusbar.views.MiuiBatteryMeterView")

        batteryMeterViewClass.findMethodOrNull { name("onBatteryStyleChanged") }?.createHook {
            after { param ->
                val target = param.thisObject
                hideBatteryIcon(target)
                hideChargingIcon(target)
            }
        }

        batteryMeterViewClass.findMethodOrNull { name("updateAll") }?.createHook {
            after { param ->
                val target = param.thisObject
                hideBatteryIcon(target)
                hideBatteryPercent(target)
                hideChargingIcon(target)
            }
        }

        batteryMeterViewClass.findMethodOrNull { name("updateChargeAndText") }?.createHook {
            after { param ->
                val target = param.thisObject
                hideBatteryPercent(target)
                hideChargingIcon(target)
            }
        }

        hookChargingShowAnimation(batteryMeterViewClass)
        hookInnerChargingIcons()
    }

    private fun hookChargingShowAnimation(batteryMeterViewClass: Class<*>) {
        batteryMeterViewClass.findMethodOrNull { name("animateShowView") }?.createBeforeHook { param ->
            suppressChargingShow(param)
        }
        batteryMeterViewClass.findMethodOrNull { name("showView") }?.createBeforeHook { param ->
            suppressChargingShow(param)
        }
    }

    private fun suppressChargingShow(param: HookParam) {
        val hideCharging = PrefsBridge.getBoolean(PREF_HIDE_CHARGING)
        val isChargingTag = param.args.getOrNull(2) == TAG_CHARGING_VIEW
        if (hideCharging && isChargingTag) {
            (param.args.getOrNull(1) as? View)?.visibility = View.GONE
            param.result = null
        }
    }

    private fun hookInnerChargingIcons() {
        val iconViewClass =
            loadClassOrNull("com.android.systemui.statusbar.views.MiuiBatteryMeterIconView")
        iconViewClass?.findMethodOrNull { name("onChargeStateChanged") }?.createHook {
            before { param ->
                if (PrefsBridge.getBoolean(PREF_HIDE_CHARGING)) {
                    param.args[0] = false
                    param.args[1] = false
                }
            }
        }

        val hollowViewClass =
            loadClassOrNull("com.android.systemui.statusbar.views.MiuiHollowBatteryMeterIconView")
        hollowViewClass?.findMethodOrNull { name("updateBatteryDrawable") }?.createHook {
            before { param ->
                if (PrefsBridge.getBoolean(PREF_HIDE_CHARGING)) {
                    param.thisObject.setBooleanField("charging", false)
                    param.thisObject.setBooleanField("quickCharging", false)
                }
            }
        }
    }

    private fun hideBatteryIcon(target: Any) {
        if (!PrefsBridge.getBoolean(PREF_HIDE_ICON)) return
        target.getObjectFieldOrNullAs<ImageView>("mBatteryIconView")?.visibility = View.GONE
        if (target.getObjectFieldOrNull("mBatteryStyle") == 1) {
            target.getObjectFieldOrNullAs<FrameLayout>("mBatteryDigitalView")?.visibility =
                View.GONE
        }
    }

    private fun hideBatteryPercent(target: Any) {
        val hideMark = PrefsBridge.getBoolean(PREF_HIDE_PERCENT) ||
            PrefsBridge.getBoolean(PREF_HIDE_PERCENT_MARK)
        if (hideMark) {
            target.getObjectFieldOrNullAs<TextView>("mBatteryPercentMarkView")?.textSize = 0F
        }
        if (PrefsBridge.getBoolean(PREF_HIDE_PERCENT)) {
            target.getObjectFieldOrNullAs<TextView>("mBatteryPercentView")?.textSize = 0F
        }
    }

    private fun hideChargingIcon(target: Any) {
        if (!PrefsBridge.getBoolean(PREF_HIDE_CHARGING)) return
        target.getObjectFieldOrNullAs<ImageView>(VIEW_BATTERY_CHARGING)?.visibility = View.GONE
    }
}
