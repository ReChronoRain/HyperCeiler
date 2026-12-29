// SPDX-License-Identifier: AGPL-3.0-or-later
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all.SignalSlotOrderOS4
import java.util.Collections

private class Slot(val name: String?)

fun testSignalSlotOrderOS4() {
    fun verify(input: List<String?>, expected: List<String?> = input) {
        val slots = ArrayList(input.map(::Slot))
        val original = slots.toList()
        val view = Collections.unmodifiableList(slots)
        repeat(2) {
            SignalSlotOrderOS4.reorder(slots, Slot::name)
            check(view.map { it.name } == expected)
            check(view.toSet() == original.toSet())
            original.indices.filter { input[it] == expected[it] }.forEach { check(view[it] === original[it]) }
        }
    }

    val optional = listOf("demo_mobile", "no_sim", "demo_wifi")
    for (mask in 0..7) {
        val absent = optional.filterIndexed { i, _ -> mask and (1 shl i) == 0 }
        val input = listOf("mobile", "demo_mobile", "no_sim", "wifi", "demo_wifi") - absent.toSet()
        val output = listOf("wifi", "demo_wifi", "mobile", "demo_mobile", "no_sim") - absent.toSet()
        verify(input, output)
        fun interleave(signals: List<String>) = listOf("hd", "airplane") +
            signals.flatMap { listOf(it, "vendor") }
        verify(interleave(input), interleave(output))
        for (duplicate in input) verify(input + duplicate)
    }
    verify(listOf("mobile", "no_sim", "demo_wifi"))
    verify(listOf("demo_mobile", "wifi"))
    verify(listOf("mobile", null, "wifi"))
    verify(emptyList())
    println("PASS OS4 Wi-Fi/mobile slot layouts, optional signals, holder identity and ambiguous input")
}
