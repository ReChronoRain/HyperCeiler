// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.network

internal object NetworkSpeedPolicy {
    // The preference may be absent until the user moves the slider.
    const val DEFAULT_KIB = 64

    fun thresholdBytes(kib: Int): Long = kib.coerceIn(1, 2048) * 1024L

    fun arrow(icon: Int, upload: Boolean, slow: Boolean): String {
        if (upload) return when (icon) {
            2 -> if (slow) "△" else "▲"
            3 -> if (slow) " ▵" else " ▴"
            4 -> if (slow) " ☖" else " ☗"
            5 -> "↑"
            6 -> "⇧"
            else -> ""
        }
        return when (icon) {
            2 -> if (slow) "▽" else "▼"
            3 -> if (slow) " ▿" else " ▾"
            4 -> if (slow) " ⛉" else " ⛊"
            5 -> "↓"
            6 -> "⇩"
            else -> ""
        }
    }

    /** null keeps the stock meter. An empty string clears a previously displayed speed. */
    inline fun render(
        style: Int,
        tx: Long,
        rx: Long,
        threshold: Long,
        hideSlow: Boolean,
        hideTogether: Boolean,
        total: (Long) -> String,
        direction: (speed: Long, upload: Boolean, slow: Boolean) -> String
    ): String? {
        if (style != 3 && style != 4) {
            val sum = tx + rx
            if (hideSlow && sum < threshold) return ""
            return if (style == 1 || style == 2) total(sum) else null
        }

        val txLow = tx < threshold
        val rxLow = rx < threshold
        if (hideSlow && txLow && rxLow) return ""

        val separate = hideSlow && !hideTogether
        val up = if (separate && txLow) "" else direction(tx, true, txLow)
        val down = if (separate && rxLow) "" else direction(rx, false, rxLow)
        return when {
            // Preserve the row of a single remaining direction in the two-line layout.
            style == 4 -> "$up\n$down"
            up.isEmpty() -> down
            down.isEmpty() -> up
            else -> "$up $down"
        }
    }
}
