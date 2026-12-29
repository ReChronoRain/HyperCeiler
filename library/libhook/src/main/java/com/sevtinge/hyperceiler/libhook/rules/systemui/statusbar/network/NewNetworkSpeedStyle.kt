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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.network

import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.lang.ref.WeakReference
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.battery.BatteryDetailIndicator
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import io.github.lingqiqi5211.ezhooktool.core.java.Constructors
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHooks

object NewNetworkSpeedStyle : BaseHook() {
    private val viewInitedTag = getFakeResId("view_inited_tag")

    private val fixedWidth by lazy {
        PrefsBridge.getInt("system_ui_statusbar_network_speed_fixedcontent_width", 10)
    }
    private val networkStyle by lazy {
        PrefsBridge.getStringAsInt("system_ui_statusbar_network_speed_style", 0)
    }

    private val lineSpacing by lazy {
        PrefsBridge.getInt("system_ui_statusbar_network_speed_spacing_margin", 16)
    }
    private val bold by lazy {
        PrefsBridge.getStringAsInt("system_ui_statusbar_network_speed_font_style", 0)
    }
    private val fontSize by lazy {
        PrefsBridge.getInt("system_ui_statusbar_network_speed_font_size", 13)
    }
    private val fontSizeEnable by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_network_speed_font_size_enable")
    }
    private val align by lazy {
        PrefsBridge.getStringAsInt("system_ui_statusbar_network_speed_align", 1)
    }

    override fun init() {
        val nsvCls = loadClassOrNull("com.android.systemui.statusbar.views.NetworkSpeedView", lpparam.classLoader) ?: return
        val width = if (isMoreHyperOSVersion(4f)) NetworkSpeedWidthOS4(fixedWidth) else null
        if (width != null) {
            registerHotReloadCleanup { width.close() }
            runCatching { width.observe(PrefsBridge.getSharedPreferences()) }
        }
        Constructors.find(nsvCls)
            .toList().createAfterHooks { param ->
                    val meter = param.thisObject as View
                    if (meter.getTag(viewInitedTag) != null || "slot_text_icon" == meter.tag || BatteryDetailIndicator.isCreatingCustomIcon) {
                        return@createAfterHooks
                    }
                    meter.setTag(viewInitedTag, true)

                    if (width == null && fixedWidth > 10) {
                        var lp = meter.layoutParams
                        val viewWidth = (meter.resources.displayMetrics.density * fixedWidth).toInt()
                        if (lp == null) {
                            lp = ViewGroup.LayoutParams(viewWidth, -1)
                        } else {
                            lp.width = viewWidth
                        }
                        meter.layoutParams = lp
                    }

                    val layoutListener = object : View.OnLayoutChangeListener {
                        override fun onLayoutChange(
                            v: View, left: Int, top: Int, right: Int, bottom: Int,
                            oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int
                        ) {
                            if ("slot_text_icon" == meter.tag) {
                                v.removeOnLayoutChangeListener(this)
                                return
                            }
                            val number = meter.getObjectField("mNetworkSpeedNumberText") as? TextView
                            val unit = meter.getObjectField("mNetworkSpeedUnitText") as? TextView

                            if (number != null && unit != null) {
                                // 成功获取视图后，移除监听器以避免重复执行
                                v.removeOnLayoutChangeListener(this)
                                applyStyle(meter, number, unit)
                                width?.apply(meter)
                            }
                        }
                    }
                    meter.addOnLayoutChangeListener(layoutListener)
                    val target = WeakReference(meter)
                    val listener = WeakReference(layoutListener)
                    BaseHook.registerHotReloadCleanup {
                        listener.get()?.let { target.get()?.removeOnLayoutChangeListener(it) }
                    }
            }

        runCatching {
            nsvCls.declaredMethods.filter {
                it.name in listOf("onFinishInflate", "onDensityOrFontScaleChanged", "onMiuiThemeChanged") || it.name.startsWith("updateResources")
            }.createAfterHooks {
                val meter = it.thisObject as? View
                if (meter == null || "slot_text_icon" == meter.tag) {
                    return@createAfterHooks
                }
                val number = meter.getObjectField("mNetworkSpeedNumberText") as? TextView
                val unit = meter.getObjectField("mNetworkSpeedUnitText") as? TextView
                if (number != null && unit != null) {
                    applyStyle(meter, number, unit)
                    width?.apply(meter)
                }
            }
        }
    }

    private fun applyStyle(meter: View, number: TextView, unit: TextView) {
        if (networkStyle != 0) {
            unit.visibility = View.GONE
            if (networkStyle == 2 || networkStyle == 4) {
                number.isSingleLine = false
                number.maxLines = 2
            }
            textFont(number) // 加粗
            margin(number) // 偏移量设置
            align(number) // 水平对齐
            textSize(number) // 网速字体大小调整
            textLineSpacing(number) // 网速行间距调整
        } else {
            // 加粗
            textFont(number)
            textFont(unit)
            // 偏移量设置
            margin(number)
            margin(unit)
            // 水平对齐官方的寄，改不了
            textSize(number) // 网速字体大小调整
            textSize(unit) // 网速字体大小调整
        }
    }


    private fun textLineSpacing(id: TextView) {
        if (networkStyle == 2 || networkStyle == 4) {
            id.setLineSpacing(0f, lineSpacing * 0.05f)
        }
    }

    private fun textFont(id: TextView) {
        when (bold) {
            1 -> id.typeface = Typeface.DEFAULT
            2 -> id.typeface = Typeface.DEFAULT_BOLD
        }
    }

    private fun textSize(id: TextView) {
        if (fontSizeEnable) {
            val setSize = when (networkStyle) {
                0, 2, 4 -> fontSize * 0.5f
                else -> fontSize.toFloat()
            }

            id.setTextSize(TypedValue.COMPLEX_UNIT_DIP, setSize)
        }
    }

    private fun align(id: TextView) {
        id.gravity = when (align) {
            2 -> Gravity.START or Gravity.CENTER_VERTICAL
            4 -> Gravity.END or Gravity.CENTER_VERTICAL
            else -> Gravity.CENTER
        }
    }

    private fun margin(id: TextView) {
        val leftMargin = dp2px(
            PrefsBridge.getInt("system_ui_statusbar_network_speed_left_margin", 0) * 0.5f
        )
        val rightMargin = dp2px(
            PrefsBridge.getInt("system_ui_statusbar_network_speed_right_margin", 0) * 0.5f
        )
        val verticalOffset = PrefsBridge.getInt("system_ui_statusbar_network_speed_vertical_offset", 40)
        val topMargin = if (verticalOffset != 40) {
            dp2px((verticalOffset - 40) * 0.1f)
        } else {
            0
        }

        id.setPaddingRelative(leftMargin, topMargin, rightMargin, 0)
        if (networkStyle != 0) {
            id.translationX = 0f
            id.translationY = 0f
        }
    }
}
