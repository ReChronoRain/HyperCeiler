// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock

import android.widget.TextView
import java.util.WeakHashMap

/** Own the alignment only while this clock is displaying two lines. */
internal class ClockLineAlignment {
    private data class Override(val original: Int, val applied: Int)

    private val changes = WeakHashMap<TextView, Override>()

    fun apply(view: TextView, requested: Int?) {
        val current = view.textAlignment
        val previous = changes[view]
        val owned = previous?.takeIf { it.applied == current }
        if (previous != null && owned == null) changes.remove(view)

        val target = requested ?: owned?.original ?: return
        if (requested == null) changes.remove(view)
        if (current == target) return

        val oldLayout = view.layout
        view.textAlignment = target
        if (requested != null) {
            changes[view] = Override(owned?.original ?: current, target)
        }

        // The formatter skips identical text. Some ROMs keep the existing
        // paragraph layout even after textAlignment changes. Rebuild it once,
        // preserving the original CharSequence and its spans.
        if (oldLayout != null && oldLayout.lineCount > 1 && view.layout === oldLayout) {
            view.text = view.text
        }
    }
}
