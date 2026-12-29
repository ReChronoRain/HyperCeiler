// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import java.lang.ref.WeakReference
import java.util.IdentityHashMap

/** 同一电池保护页只注册一次，重载时清理本批订阅。 */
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
                // 读取过程中可能发生重载，写入前再次确认页面仍在监听。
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

    // 重载可能在后台线程执行。关闭后不再允许旧实例绑定新页面。
    @Synchronized
    fun close() {
        closed = true
        subscriptions.values.forEach { it.stop() }
        subscriptions.clear()
    }
}
