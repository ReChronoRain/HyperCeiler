// SPDX-License-Identifier: AGPL-3.0-or-later
import android.content.Context
import android.content.Intent
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.BatteryTemperature
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.ChargeTemperatureUpdates
import kotlin.concurrent.thread

fun testChargeTemperatureUpdates() {
    // Equal fragments still own different receivers. A closing screen can overlap its successor.
    data class Screen(val id: Int)
    val first = Screen(1)
    val second = Screen(1)
    val context = Context()
    val oldRow = Any()
    val row = Any()
    val writes = mutableListOf<Pair<Any, String>>()
    val errors = mutableListOf<Throwable>()
    fun generation() = ChargeTemperatureUpdates(
        update = { target, label -> writes.add(target to label) },
        onError = { errors.add(it) }
    )
    val updates = generation()
    repeat(50) {
        updates.bind(first, context, oldRow)
        val retired = context.receivers.single()
        updates.bind(first, context, row)
        val live = context.receivers.single()
        retired.onReceive(context, Intent(257))
        live.onReceive(context, Intent(211, "unrelated"))
        live.onReceive(context, Intent(null))
        live.onReceive(context, Intent(319))
        check(writes.single() == row to BatteryTemperature.display(319))
        writes.clear()
        updates.unbind(first)
        updates.unbind(first)
        live.onReceive(context, Intent(219))
        check(writes.isEmpty() && context.receivers.isEmpty())
    }
    check(context.registrations == 100 && context.removals == 100)

    context.denied = true
    check(runCatching { updates.bind(first, context, oldRow) }.exceptionOrNull() is SecurityException)
    context.denied = false
    updates.bind(first, context, oldRow)
    updates.bind(second, context, row)
    check(context.receivers.size == 2)
    updates.unbind(first)
    val live = context.receivers.single()
    live.onReceive(context, Intent(320))
    check(writes.single() == row to BatteryTemperature.display(320))
    updates.bind(first, context, oldRow)
    val delayed = context.receivers.toList()
    thread { updates.close() }.join()
    check(context.receivers.isEmpty() && context.removals == context.registrations)
    updates.close()
    updates.bind(first, context, oldRow)
    check(context.receivers.isEmpty())
    val replacement = generation()
    replacement.bind(second, context, row)
    delayed.forEach { it.onReceive(context, Intent(201)) }
    check(writes.size == 1)
    context.receivers.single().onReceive(context, Intent(345))
    check(writes.last() == row to BatteryTemperature.display(345))
    replacement.close()
    val draining = generation()
    draining.bind(second, context, row)
    val inFlight = Intent(369).apply { whileReading = { thread { draining.close() }.join() } }
    val beforeClose = writes.size
    context.receivers.single().onReceive(context, inFlight)
    check(writes.size == beforeClose) { "Retired receiver wrote a row after close" }
    check(context.receivers.isEmpty() && context.removals == context.registrations && errors.isEmpty())
    println("PASS: 50 screen cycles, replacement, duplicate close, stale deliveries and close during a read")
}
