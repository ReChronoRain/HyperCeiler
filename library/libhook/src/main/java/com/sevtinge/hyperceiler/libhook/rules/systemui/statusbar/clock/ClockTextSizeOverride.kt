// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock

import android.util.TypedValue
import android.widget.TextView
import java.util.WeakHashMap
import kotlin.math.abs

/** The default slider value means the size chosen by SystemUI for this view. */
internal class ClockTextSizeOverride {
    private data class Change(val originalPx: Float, val appliedPx: Float)

    private val changes = WeakHashMap<TextView, Change>()

    @Synchronized
    fun apply(view: TextView, requestedDp: Float) {
        val currentPx = view.textSize
        val previous = changes[view]
        // A theme or font-scale refresh can independently replace our size.
        // Do not undo such a change, or keep the previous theme as the default.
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
