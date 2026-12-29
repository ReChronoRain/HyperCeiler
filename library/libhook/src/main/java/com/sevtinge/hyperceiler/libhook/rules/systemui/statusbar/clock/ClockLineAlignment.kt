// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock

import android.widget.TextView
import java.util.WeakHashMap

/** 只在时钟显示双排时调整对齐方式，退出后恢复原值。 */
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

        // 当显示内容不变且系统仍复用旧的多行布局时，重新交给控件排版，保留原文和样式。
        if (oldLayout != null && oldLayout.lineCount > 1 && view.layout === oldLayout) {
            val content = view.text
            view.text = content
        }
    }
}
