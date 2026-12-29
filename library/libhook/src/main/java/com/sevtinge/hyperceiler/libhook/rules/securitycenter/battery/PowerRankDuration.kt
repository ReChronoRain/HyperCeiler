// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery

import java.util.Locale

/** OS4 app rows report processor time in milliseconds, including background work. */
internal object PowerRankDuration {
    private const val APP = 6
    private const val SEPARATOR = " | "

    fun append(original: String, drainType: Int, cpuMillis: Long): String? {
        if (drainType != APP || cpuMillis <= 0 || original.count { it == '|' } != 1) return null
        val split = original.indexOf(SEPARATOR)
        if (split <= 0 || original.contains("CPU", ignoreCase = true)) return null
        val percent = original.substring(split + SEPARATOR.length)
        if (percent.none(Char::isDigit) || percent.none { it == '%' || it == '٪' || it == '％' }) return null
        if (original.substring(0, split).none(Char::isDigit)) return null

        val seconds = cpuMillis / 1000
        val elapsed = if (seconds == 0L) "<1s" else String.format(
            Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60
        )
        return "$original${SEPARATOR}CPU $elapsed"
    }
}
