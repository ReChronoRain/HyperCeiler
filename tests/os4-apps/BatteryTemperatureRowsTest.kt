// SPDX-License-Identifier: AGPL-3.0-or-later
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.widget.TextView
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.BatteryTemperature
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.BatteryTemperatureRows
import kotlin.concurrent.thread

fun testBatteryTemperatureRows() {
    val errors = mutableListOf<Throwable>()
    val rows = BatteryTemperatureRows { errors.add(it) }
    val root = View()
    val row = TextView()
    val context = row.context
    row.text = BatteryTemperature.display(319)
    root.post { root.child = row }
    rows.afterViewCreated(root)
    rows.afterViewCreated(root)
    check(row.listeners.isEmpty())
    Looper.drain()
    check(row.listeners.size == 1 && context.receivers.isEmpty())
    repeat(50) {
        row.attach()
        val receiver = context.receivers.single()
        receiver.onReceive(context, Intent(321))
        check(row.text == BatteryTemperature.display(321))
        val writes = row.writes
        receiver.onReceive(context, Intent(321))
        receiver.onReceive(context, Intent(351, "other"))
        receiver.onReceive(context, Intent(null))
        check(row.writes == writes)
        row.detach()
        receiver.onReceive(context, Intent(401))
        check(context.receivers.isEmpty() && row.text == BatteryTemperature.display(321))
    }
    context.denied = true
    row.attach()
    row.detach()
    check(errors.single() is SecurityException && context.receivers.isEmpty())
    context.denied = false
    row.attach()
    val attached = TextView().apply { attach() }
    val next = View().apply { child = attached }
    rows.afterViewCreated(next)
    val absent = TextView().apply { attach() }
    rows.afterViewCreated(View().apply { child = absent; resources.id = 0 })
    rows.afterViewCreated(View().apply { child = View() })
    Looper.drain()
    check(absent.listeners.isEmpty() && absent.context.receivers.isEmpty())
    attached.context.receivers.single().onReceive(attached.context, Intent(409))
    check(attached.text == BatteryTemperature.display(409) && row.text == BatteryTemperature.display(321))
    val queued = TextView().apply { attach() }
    rows.afterViewCreated(View().apply { child = queued })
    val stale = context.receivers.single()
    thread { rows.close() }.join()
    check(context.receivers.isEmpty() && attached.context.receivers.isEmpty())
    stale.onReceive(context, Intent(298))
    check(row.text == BatteryTemperature.display(321))
    Looper.drain()
    check(row.listeners.isEmpty() && attached.listeners.isEmpty() && queued.listeners.isEmpty())
    row.detach()
    row.attach()
    rows.close()
    check(context.receivers.isEmpty() && context.registrations == context.removals)
    check(errors.size == 1)
    println("PASS: battery tab delayed inflation, live readings, 50 reattachments, overlap, denial and reload")
}
