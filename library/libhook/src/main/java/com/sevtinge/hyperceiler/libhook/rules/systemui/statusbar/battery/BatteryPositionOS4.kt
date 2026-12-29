// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.battery

import android.view.View
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook

/** 澎湃 OS 4 外显电量布局完成后，交换百分比与电池图标的水平位置。 */
object BatteryPositionOS4 : BaseHook() {
    override fun init() {
        val meter = loadClass("com.android.systemui.statusbar.views.MiuiBatteryMeterView")
        val icon = meter.getDeclaredField("mBatteryDigitalView").apply { isAccessible = true }
        val percent = meter.getDeclaredField("mBatteryPercentContainer").apply { isAccessible = true }
        val style = meter.getDeclaredField("mBatteryStyle").apply { isAccessible = true }
        val layout = meter.getDeclaredMethod(
            "onLayout", Boolean::class.java, Int::class.java, Int::class.java, Int::class.java, Int::class.java
        )
        layout.createAfterHook { param ->
            val host = param.thisObject
            val completed = !param.hasThrowable && !param.isSkipped
            if (completed && host is View && style.get(host) == 3) {
                swap(host, icon.get(host) as? View, percent.get(host) as? View)
            }
        }
    }

    // 四代按字段布局，不移动子节点。只交换仍在当前外显容器中且互不重叠的两项。
    private fun swap(host: View, image: View?, text: View?) {
        if (image == null || text == null) return
        if (!ready(host, image) || !ready(host, text)) return
        val rtl = host.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val originalOrder = if (rtl) text.right <= image.left else image.right <= text.left
        if (!originalOrder) return
        val moveImage = if (rtl) text.left - image.left else text.right - image.right
        val moveText = if (rtl) image.right - text.right else image.left - text.left
        image.offsetLeftAndRight(moveImage)
        text.offsetLeftAndRight(moveText)
    }

    private fun ready(host: View, child: View): Boolean =
        child.parent === host && child.visibility == View.VISIBLE && child.width > 0
}
