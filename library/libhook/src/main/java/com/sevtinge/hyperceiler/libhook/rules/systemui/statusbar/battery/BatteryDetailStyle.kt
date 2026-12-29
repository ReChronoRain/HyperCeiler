// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.battery

/** An immutable formatting revision shared by the sampler and the status bar. */
internal data class BatteryDetailStyle(
    val content: Int,
    val hideUnit: Int,
    val reverseOrder: Boolean,
    val singleRow: Boolean,
    val fontSizeEnable: Boolean,
    val fontSize: Int,
    val lineSpacing: Int,
    val bold: Boolean,
    val align: Int,
    val fixedWidth: Int,
    val leftMargin: Int,
    val rightMargin: Int,
    val verticalOffset: Int,
    val tempDecimal: Boolean,
    val fixCurrentRatio: Boolean,
    val onlyInCharge: Boolean,
    val updateSpacing: Int,
    val tempSource: Int,
    val customTempPath: String,
    val positive: Boolean,
    val wattPositive: Boolean
) {
    // Keep typography and layout intact when only the reading or cadence changes.
    fun needsLayout(previous: BatteryDetailStyle): Boolean =
        copy(
            reverseOrder = previous.reverseOrder, hideUnit = previous.hideUnit,
            tempDecimal = previous.tempDecimal, fixCurrentRatio = previous.fixCurrentRatio,
            onlyInCharge = previous.onlyInCharge, updateSpacing = previous.updateSpacing,
            tempSource = previous.tempSource, customTempPath = previous.customTempPath,
            positive = previous.positive, wattPositive = previous.wattPositive
        ) != previous

    // The kernel usually reports microamps. Some devices already report milliamps.
    fun currentMilliAmps(raw: Int): Int = -Math.round(raw / if (fixCurrentRatio) 1f else 1000f)

    val intervalMs: Long get() = updateSpacing.coerceIn(1, 10) * 1000L

    companion object {
        const val BOARD_SENSOR_TEMP_PATH = "/sys/class/thermal/thermal_message/board_sensor_temp"
        private const val PREFIX = "system_ui_statusbar_battery_detail_"
        private val fields = setOf(
            "content", "hide_unit", "reverse_order", "single_row", "font_size_enable",
            "font_size", "spacing_margin", "bold", "align", "fixed_width",
            "left_margin", "right_margin", "vertical_offset_v2",
            "temp_decimal", "fix_current_ratio", "in_charge", "update_spacing",
            "temp_source", "custom_temp_path", "positive", "watt_positive"
        )

        fun observes(key: String?): Boolean {
            if (key == null) return true // SharedPreferences.clear()
            val name = key.removePrefix("prefs_key_")
            return name.startsWith(PREFIX) && name.substring(PREFIX.length) in fields
        }

        fun read(
            flag: (String) -> Boolean,
            integer: (String, Int) -> Int,
            choice: (String, Int) -> Int,
            text: (String, String) -> String
        ) = BatteryDetailStyle(
            choice(PREFIX + "content", 1),
            choice(PREFIX + "hide_unit", 0),
            flag(PREFIX + "reverse_order"),
            flag(PREFIX + "single_row"),
            flag(PREFIX + "font_size_enable"),
            integer(PREFIX + "font_size", 13),
            integer(PREFIX + "spacing_margin", 16),
            flag(PREFIX + "bold"),
            choice(PREFIX + "align", 1),
            integer(PREFIX + "fixed_width", 10),
            integer(PREFIX + "left_margin", 0),
            integer(PREFIX + "right_margin", 0),
            integer(PREFIX + "vertical_offset_v2", 40),
            flag(PREFIX + "temp_decimal"),
            flag(PREFIX + "fix_current_ratio"),
            flag(PREFIX + "in_charge"),
            integer(PREFIX + "update_spacing", 2),
            choice(PREFIX + "temp_source", 0),
            text(PREFIX + "custom_temp_path", BOARD_SENSOR_TEMP_PATH),
            flag(PREFIX + "positive"),
            flag(PREFIX + "watt_positive")
        )

        // Decode one remote snapshot. Missing keys revert to their XML defaults.
        // A type mismatch or an invalid range must not partially restyle a live view.
        fun fromSnapshot(values: Map<String, *>): BatteryDetailStyle? {
            var valid = true
            fun <T> checked(value: T?, fallback: T): T {
                if (value == null) valid = false
                return value ?: fallback
            }
            val next = read(
                flag = { key ->
                    val value = values["prefs_key_" + key]
                    if (value == null) false else checked(value as? Boolean, false)
                },
                integer = { key, default ->
                    val value = values["prefs_key_" + key]
                    if (value == null) default else checked(value as? Int, default)
                },
                choice = { key, default ->
                    val value = values["prefs_key_" + key]
                    if (value == null) default else checked((value as? String)?.toIntOrNull(), default)
                },
                text = { key, default ->
                    val value = values["prefs_key_" + key]
                    if (value == null) default else checked(value as? String, default)
                }
            )
            return next.takeIf {
                valid && it.tempSource in 0..4 && it.updateSpacing in 1..10 && it.content in 1..5 && it.hideUnit in 0..3 && it.align in 1..4 &&
                    it.fontSize in 8..40 && it.lineSpacing in 14..22 && it.fixedWidth in 10..150 &&
                    it.leftMargin in 0..16 && it.rightMargin in 0..16 && it.verticalOffset in 0..80
            }
        }
    }
}
