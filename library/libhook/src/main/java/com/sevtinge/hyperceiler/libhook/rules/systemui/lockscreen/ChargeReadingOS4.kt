/*
 * This file is part of HyperCeiler, licensed under AGPL-3.0-or-later.
 */
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen

import java.util.Locale
import kotlin.math.abs

internal object ChargeReadingOS4 {
    fun intervalMillis(steps: Int) = steps.coerceIn(2, 10) * 500L

    fun isChargingHint(level: Int?, charged: Boolean) =
        if (level != null && level in 0..100) level < 100 else !charged

    // BatteryManager reports microamps. The sticky battery broadcast reports
    // millivolts and tenths of a degree Celsius. OEMs disagree about the sign.
    fun append(
        stock: String, microamps: Int, millivolts: Int, temperature: Int?,
        showMilliamps: Boolean, locale: Locale = Locale.getDefault()
    ): String {
        // Near the charge limit current can drop to zero. Only MIN_VALUE
        // denotes an unavailable BatteryManager integer reading on OS4.
        if (stock.isBlank() || microamps == Int.MIN_VALUE ||
            millivolts <= 0 || millivolts > 20000
        ) return stock
        val amps = abs(microamps) / 1_000_000.0
        val volts = millivolts / 1000.0
        val current = if (showMilliamps) "${abs(microamps) / 1000} mA" else
            String.format(locale, "%.1f A", amps)
        val temp = if (temperature != null && temperature in -500..1000)
            String.format(locale, " · %.1f ℃", temperature / 10.0) else ""
        return stock + temp + String.format(locale, "\n%s · %.1f V · %.2f W", current, volts, amps * volts)
    }
}
