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
    private const val CHARGE_FRAGMENT = "com.miui.powercenter.nightcharge.ChargeProtectFragment"

    fun formatter(candidates: List<Method>): Method? = candidates.singleOrNull {
        it.declaringClass.name == CHARGE_FRAGMENT && Modifier.isPrivate(it.modifiers) &&
            !it.isSynthetic && Modifier.isStatic(it.modifiers) && it.returnType == String::class.java &&
            it.parameterTypes.singleOrNull() == Context::class.java
    }

    // 读取失败时沿用原来的温度文案。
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
