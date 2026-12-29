#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-or-later
# 使用 Kotlin 命令行编译器运行主机回归，无需手机。
set -euo pipefail
cd "$(dirname "$0")"
src=../../library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/securitycenter/battery
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
cat > "$work/Manager.kt" <<'EOF'
package android.os

object BatteryManager {
    const val EXTRA_TEMPERATURE = "temperature"
}
EOF
cat > "$work/Context.kt" <<'EOF'
package android.content

class IntentFilter(val action: String)

abstract class BroadcastReceiver {
    abstract fun onReceive(context: Context, intent: Intent)
}

class Intent(private val temperature: Int?, val action: String = ACTION_BATTERY_CHANGED) {
    companion object {
        const val ACTION_BATTERY_CHANGED = "android.intent.action.BATTERY_CHANGED"
    }

    var whileReading: (() -> Unit)? = null

    fun getIntExtra(name: String, default: Int): Int {
        check(name == "temperature")
        whileReading?.invoke()
        return temperature ?: default
    }
}

class Context(private val battery: Intent? = null, var denied: Boolean = false) {
    companion object {
        const val RECEIVER_NOT_EXPORTED = 4
    }

    val receivers = mutableSetOf<BroadcastReceiver>()
    var registrations = 0
    var removals = 0

    fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter): Intent? {
        check(receiver == null && filter.action == Intent.ACTION_BATTERY_CHANGED)
        if (denied) throw SecurityException()
        return battery
    }

    fun registerReceiver(receiver: BroadcastReceiver, filter: IntentFilter, flags: Int): Intent? {
        check(flags == RECEIVER_NOT_EXPORTED && filter.action == Intent.ACTION_BATTERY_CHANGED)
        if (denied) throw SecurityException()
        check(receivers.add(receiver))
        registrations++
        return battery
    }

    fun unregisterReceiver(receiver: BroadcastReceiver) {
        check(receivers.remove(receiver))
        removals++
    }
}
EOF
"${KOTLINC:-kotlinc}" "$work/Manager.kt" "$work/Context.kt" ChargeTemperatureTest.kt \
    "$src/BatteryTemperature.kt" "$src/ChargeTemperatureUpdates.kt" -d "$work/check.jar"
"${KOTLIN:-kotlin}" -classpath "$work/check.jar" com.miui.powercenter.nightcharge.ChargeTemperatureTestKt
