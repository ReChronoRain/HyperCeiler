// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Locale

internal object BatteryTemperature {
    const val CHARGE_FRAGMENT = "com.miui.powercenter.nightcharge.ChargeProtectFragment"
    private const val BATTERY_FRAGMENT = "com.miui.powercenter.BatteryFragment"

    fun isFormatter(method: Method): Boolean =
        !method.isSynthetic && Modifier.isStatic(method.modifiers) &&
            method.returnType == String::class.java &&
            method.parameterTypes.singleOrNull() == Context::class.java

    fun surfaceMethods(candidates: List<Method>): List<Method> =
        candidates.filter { Modifier.isPrivate(it.modifiers) && isFormatter(it) }
            .groupBy { it.declaringClass.name }
            .filterKeys { it == CHARGE_FRAGMENT || it == BATTERY_FRAGMENT }
            .values.mapNotNull { it.singleOrNull() }

    // Preserve the stock label if no sticky broadcast or temperature reading is available.
    fun fromBattery(intent: Intent?): Int? =
        intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeIf { it in -500..1000 }

    fun display(tenths: Int, locale: Locale = Locale.getDefault()): String =
        String.format(locale, "%.1f℃", tenths / 10.0)

    fun read(context: Context): Int? = try {
        fromBattery(context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))
    } catch (_: RuntimeException) {
        null
    }
}
