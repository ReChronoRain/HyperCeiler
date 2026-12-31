// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock

import java.lang.reflect.Modifier
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** 展开通知面板时同步大时钟字号和两个方向的缩放比例。 */
internal class HeaderClockSizeOS4(private val density: (Any) -> Float) {
    private data class Change(val original: Int, val applied: Int)
    private val controllers = WeakHashMap<Any, Change?>()

    @Synchronized
    fun track(controller: Any, sizeDp: Int) {
        runCatching {
            val owner = controller.javaClass
            val shade = owner.getField("shadeHeaderNotificationClockTextSize")
            val expanded = owner.getField("bigTimeSize")
            val scale = owner.getField("clockScale")
            val inverse = owner.getField("clockScaleEnlarge")
            val small = owner.getField("statusBarClockSize").getInt(controller)
            val unsupportedField = listOf(shade, expanded, scale, inverse).any {
                Modifier.isFinal(it.modifiers) || Modifier.isStatic(it.modifiers)
            }
            if (unsupportedField) return
            if (scale.type != Float::class.java || inverse.type != Float::class.java) return
            if (shade.type != Int::class.java || expanded.type != Int::class.java) return
            val current = shade.getInt(controller)
            val big = expanded.getInt(controller)
            val previous = controllers[controller]
            val owned = previous?.takeIf { current == it.applied }
            val original = owned?.original ?: current
            if (small <= 0 || original <= 0) return
            controllers[controller] = owned

            // 外屏等特殊布局可能使用独立时钟，保留它们的字号和缩放比例。
            val normal = big == current || big == previous?.applied
            val target = if (sizeDp <= 0 || sizeDp == 50 || !normal) {
                original
            } else {
                (sizeDp * density(controller)).roundToInt()
            }
            if (target <= 0) return
            if (target == original && owned == null && previous == null) return
            if (current != target) shade.setInt(controller, target)
            if (normal) {
                expanded.setInt(controller, target)
                scale.setFloat(controller, small.toFloat() / target)
                inverse.setFloat(controller, target.toFloat() / small)
            }
            controllers[controller] = if (target != original) Change(original, target) else null
        }
    }

    @Synchronized
    fun refresh(sizeDp: Int) {
        controllers.keys.toList().forEach { track(it, sizeDp) }
    }

    @Synchronized
    fun clear() {
        refresh(50)
        controllers.clear()
    }
}
