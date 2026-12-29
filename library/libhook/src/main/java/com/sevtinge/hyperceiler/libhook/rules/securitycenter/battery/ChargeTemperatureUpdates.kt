// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import java.lang.ref.WeakReference
import java.util.IdentityHashMap

/** One non-exported receiver per live ChargeProtectFragment, scoped to one hook generation. */
internal class ChargeTemperatureUpdates(
    private val update: (Any, String) -> Unit,
    private val onError: (Throwable) -> Unit
) {
    private val subscriptions = IdentityHashMap<Any, Receiver>()
    private var closed = false

    private inner class Receiver(val context: Context, row: Any) : BroadcastReceiver() {
        private val preference = WeakReference(row)
        @Volatile private var listening = true

        override fun onReceive(context: Context, intent: Intent) {
            if (!listening || intent.action != Intent.ACTION_BATTERY_CHANGED) return
            val row = preference.get() ?: return
            runCatching {
                val reading = BatteryTemperature.fromBattery(intent) ?: return
                val text = BatteryTemperature.display(reading)
                // A concurrent reload can retire this receiver during the read.
                // Serialize the final delivery with unbind and close.
                synchronized(this@ChargeTemperatureUpdates) {
                    if (listening && !closed) update(row, text)
                }
            }.onFailure(onError)
        }

        fun stop() {
            listening = false
            runCatching { context.unregisterReceiver(this) }.onFailure(onError)
        }
    }

    @Synchronized
    fun bind(fragment: Any, context: Context, row: Any) {
        if (closed) return
        unbind(fragment)
        val receiver = Receiver(context, row)
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), Context.RECEIVER_NOT_EXPORTED)
        subscriptions[fragment] = receiver
    }

    @Synchronized
    fun unbind(fragment: Any) {
        subscriptions.remove(fragment)?.stop()
    }

    // Hot reload can run off the main thread. Do not leave a pending cleanup Runnable
    // holding the old module or allow a later bind to reopen a retired generation.
    @Synchronized
    fun close() {
        closed = true
        subscriptions.values.forEach { it.stop() }
        subscriptions.clear()
    }
}
