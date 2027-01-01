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

import android.graphics.Typeface
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs

/** Customizes status bar battery percentage text style and margins. */
object BatteryStyle : BaseHook() {
    private val fontSize by lazy {
        PrefsBridge.getInt("system_ui_status_bar_battery_style_font_size", 15) * 0.5f
    }
    private val fontSizeMark by lazy {
        PrefsBridge.getInt("system_ui_status_bar_battery_style_font_mark_size", 15) * 0.5f
    }
    private val verticalOffset by lazy {
        PrefsBridge.getInt("system_ui_status_bar_battery_style_vertical_offset", 8)
    }
    private val verticalOffsetMark by lazy {
        PrefsBridge.getInt("system_ui_status_bar_battery_style_vertical_offset_mark", 27)
    }
    private val isChangeLocation by lazy {
        PrefsBridge.getBoolean("system_ui_status_bar_battery_style_change_location")
    }
    private val isHideText by lazy {
        PrefsBridge.getBoolean("system_ui_status_bar_battery_percent")
    }
    private val isEnableCustom by lazy {
        PrefsBridge.getBoolean("system_ui_status_bar_battery_style_enable_custom")
    }
    private val isEnableBold by lazy {
        PrefsBridge.getBoolean("system_ui_status_bar_battery_style_bold")
    }
    private val isEnableBatteryMark by lazy {
        PrefsBridge.getBoolean("system_ui_status_bar_battery_percent_mark")
    }

    private val mBatteryMeterViewClass by lazy {
        loadClass("com.android.systemui.statusbar.views.MiuiBatteryMeterView")
    }

    override fun init() {
        val updateAllMethod = mBatteryMeterViewClass.findMethodOrNull { name("updateAll") }
            ?: mBatteryMeterViewClass.findMethodOrNull { name("updateAll$1") }
        updateAllMethod?.createAfterHook { param ->
            hookStatusBattery(param)
        }
    }

    private fun changeLocation(
        batteryView: LinearLayout,
        mBatteryPercentView: TextView,
        mBatteryPercentMarkView: TextView
    ) {
        batteryView.removeView(mBatteryPercentView)
        batteryView.removeView(mBatteryPercentMarkView)
        batteryView.addView(mBatteryPercentMarkView, 0)
        batteryView.addView(mBatteryPercentView, 0)
    }

    private fun setBatterySize(view: TextView, size: Float) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
    }

    private fun setMargin(view1: TextView, view2: TextView) {
        // 左侧间距
        var leftMargin =
            PrefsBridge.getInt("system_ui_status_bar_battery_style_left_margin", 0)
        leftMargin = dp2px(leftMargin * 0.5f)

        // 右侧间距
        var rightMargin =
            PrefsBridge.getInt("system_ui_status_bar_battery_style_right_margin", 0)
        rightMargin = dp2px(rightMargin * 0.5f)

        // 上下偏移量
        var topMargin = 0
        if (verticalOffset != 12) {
            topMargin = dp2px((verticalOffset - 12) * 0.5f)
        }
        view1.setPaddingRelative(leftMargin, topMargin, rightMargin, 0)

        var digitRightMargin = 0
        var markRightMargin = 0
        if (isEnableBatteryMark) {
            digitRightMargin = rightMargin
        } else {
            markRightMargin = rightMargin
        }
        if (leftMargin > 0 || topMargin != 8 || digitRightMargin > 0) {
            view1.setPaddingRelative(
                leftMargin, topMargin, digitRightMargin, 0
            )
        }

        if (verticalOffsetMark < 27) {
            val marginTop =
                dp2px((verticalOffsetMark - 8) * 0.5f)
            topMargin = marginTop
        }
        if (verticalOffsetMark < 27 || markRightMargin > 0) {
            view2.setPaddingRelative(0, topMargin, markRightMargin, 0)
        }
    }

    private fun hookStatusBattery(param: HookParam) {
        val batteryView = param.thisObject as LinearLayout
        val mBatteryPercentView =
            param.thisObject.getObjectFieldOrNullAs<TextView>("mBatteryPercentView") ?: return
        val mBatteryPercentMarkView =
            param.thisObject.getObjectFieldOrNullAs<TextView>("mBatteryPercentMarkView") ?: return
        val mBatteryTextDigitView =
            param.thisObject.getObjectFieldOrNullAs<TextView>("mBatteryTextDigitView")

        // 交换电池图标与电量位置（电量外显下才能正常交换）
        // Todo：HyperOS3 因为修改了布局，需要重新适配
        if (isChangeLocation && !isHideText && !isMoreHyperOSVersion(3f)) {
            changeLocation(batteryView, mBatteryPercentView, mBatteryPercentMarkView)
        }

        // 以下功能需要启用修改
        if (!isHideText && isEnableCustom) {
            if (fontSize > 7.5) {
                mBatteryTextDigitView?.let { setBatterySize(it, fontSize) }
                setBatterySize(mBatteryPercentView, fontSize)
            }
            if (fontSizeMark > 7.5) {
                setBatterySize(mBatteryPercentMarkView, fontSizeMark)
            }

            if (isEnableBold) {
                mBatteryTextDigitView?.typeface = Typeface.DEFAULT_BOLD
                mBatteryPercentView.typeface = Typeface.DEFAULT_BOLD
            }

            // 设置边距
            setMargin(mBatteryPercentView, mBatteryPercentMarkView)
        }
    }
}
