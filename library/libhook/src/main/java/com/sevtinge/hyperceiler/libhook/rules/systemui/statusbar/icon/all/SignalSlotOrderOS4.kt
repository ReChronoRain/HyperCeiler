// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all

internal object SignalSlotOrderOS4 {
    private val order = listOf("wifi", "demo_wifi", "mobile", "demo_mobile", "no_sim")

    fun <T> reorder(slots: ArrayList<T>, nameOf: (T) -> String?) {
        // Firmware overlays can omit the demo or no-SIM slots. Require both real
        // signals and resolve every name before changing anything in SystemUI.
        val positions = linkedMapOf<String, Int>()
        for ((index, slot) in slots.withIndex()) {
            val name = nameOf(slot) ?: return
            if (name in order && positions.put(name, index) != null) return
        }
        if ("wifi" !in positions || "mobile" !in positions) return

        // mViewOnlySlots wraps this list. Keep its identity, each bound holder
        // and the positions of all unrelated slots, including any interleaved ones.
        val signals = order.mapNotNull { positions[it] }.map { slots[it] }
        positions.values.forEachIndexed { index, position -> slots[position] = signals[index] }
    }
}
