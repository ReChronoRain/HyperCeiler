// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock

/** MiuiClock is also used for keyguard_clock. Leave it and unknown OEM slots to SystemUI. */
internal object ClockSlotsOS4 {
    fun resolve(name: String): String? = when (name) {
        "clock", "big_time", "date_time", "horizontal_time", "pad_clock" -> name
        "horizontal_date_time" -> "date_time"
        else -> null
    }
}
