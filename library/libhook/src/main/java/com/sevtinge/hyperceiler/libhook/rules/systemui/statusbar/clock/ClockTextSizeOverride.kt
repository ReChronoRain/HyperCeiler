// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock

import android.util.TypedValue
import android.widget.TextView
import java.util.WeakHashMap
import kotlin.math.abs

/** 滑杆恢复默认时，还原系统为当前时钟视图设置的原始像素字号。 */
internal class ClockTextSizeOverride {
    private data class Change(val originalPx: Float, val appliedPx: Float)

    private val changes = WeakHashMap<TextView, Change>()

    @Synchronized
    fun apply(view: TextView, requestedDp: Float) {
        val currentPx = view.textSize
        val previous = changes[view]
        // 切换主题或系统字体后，原字号可能已变。此时放弃旧记录，避免覆盖系统新值。
        val owned = previous?.takeIf { it.appliedPx == currentPx }
        if (previous != null && owned == null) changes.remove(view)

        if (requestedDp <= 0f) {
            if (owned != null) {
                changes.remove(view)
                view.setTextSize(TypedValue.COMPLEX_UNIT_PX, owned.originalPx)
            }
            return
        }

        val targetPx = requestedDp * view.resources.displayMetrics.density
        if (abs(currentPx - targetPx) <= 0.5f) return
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, requestedDp)
        val appliedPx = view.textSize
        if (appliedPx != currentPx) {
            changes[view] = Change(owned?.originalPx ?: currentPx, appliedPx)
        }
    }
}
