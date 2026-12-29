// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock

import java.lang.reflect.Modifier
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** Keep the expanded size and both animation scales in sync with the header controller. */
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
            if (listOf(shade, expanded, scale, inverse).any {
                    Modifier.isFinal(it.modifiers) || Modifier.isStatic(it.modifiers)
                } || scale.type != Float::class.java || inverse.type != Float::class.java ||
                shade.type != Int::class.java || expanded.type != Int::class.java) return
            val current = shade.getInt(controller)
            val big = expanded.getInt(controller)
            val previous = controllers[controller]
            val owned = previous?.takeIf { current == it.applied }
            val original = owned?.original ?: current
            if (small <= 0 || original <= 0) return
            controllers[controller] = owned

            // A flip cover or another specialized layout can use an independent clock.
            val normal = big == current || big == previous?.applied
            val target = if (sizeDp <= 0 || sizeDp == 50 || !normal) {
                original
            } else {
                (sizeDp * density(controller)).roundToInt()
            }
            if (target <= 0 || (target == original && owned == null && previous == null)) return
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
