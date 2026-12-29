// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock

import android.graphics.Typeface
import android.widget.TextView
import java.util.WeakHashMap

/** 仅在日期小字由模块加粗时保存该控件的原字形。 */
internal class DateClockBold {
    private data class Font(val original: Typeface?, val applied: Typeface?)
    private val fonts = WeakHashMap<TextView, Font>()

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

        // 沿用当前字体和斜体状态。系统换肤时放弃旧记录，避免恢复到已过时的字体。
        val bold = Typeface.create(current, 700, current?.isItalic == true)
        view.typeface = bold
        val applied = view.typeface
        if (applied !== current) fonts[view] = Font(current, applied)
    }
}
