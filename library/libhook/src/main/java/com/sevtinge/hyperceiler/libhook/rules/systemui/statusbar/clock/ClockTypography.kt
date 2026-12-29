// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock

import android.graphics.Typeface
import android.widget.TextView
import java.util.WeakHashMap
import kotlin.math.abs

/** SystemUI can change a clock's font or line metrics independently during a theme update. */
internal class ClockTypography {
    private data class Font(val original: Typeface?, val applied: Typeface?)
    private data class Spacing(
        val originalExtra: Float,
        val originalMultiplier: Float,
        val appliedMultiplier: Float
    )

    private val fonts = WeakHashMap<TextView, Font>()
    private val spacing = WeakHashMap<TextView, Spacing>()

    @Synchronized
    fun applyBold(view: TextView, enabled: Boolean) {
        val current = view.typeface
        val previous = fonts[view]
        if (previous != null) {
            if (current === previous.applied) {
                if (enabled) return
                fonts.remove(view)
                view.typeface = previous.original
                return
            }
            fonts.remove(view)
        }
        if (!enabled || current?.isBold == true) return

        // Derive the weight from the current family and preserve an italic face.
        val bold = Typeface.create(current, 700, current?.isItalic == true)
        view.typeface = bold
        val applied = view.typeface
        if (applied !== current) fonts[view] = Font(current, applied)
    }

    @Synchronized
    fun applySpacing(view: TextView, multiplier: Float?) {
        val extra = view.lineSpacingExtra
        val current = view.lineSpacingMultiplier
        val previous = spacing[view]
        val owned = previous?.takeIf { extra == 0f && current == it.appliedMultiplier }
        if (previous != null && owned == null) spacing.remove(view)
        if (multiplier == null) {
            if (owned != null) {
                spacing.remove(view)
                view.setLineSpacing(owned.originalExtra, owned.originalMultiplier)
            }
            return
        }
        if (extra == 0f && abs(current - multiplier) <= 0.005f) return
        view.setLineSpacing(0f, multiplier)
        spacing[view] = Spacing(
            owned?.originalExtra ?: extra,
            owned?.originalMultiplier ?: current,
            multiplier
        )
    }
}
