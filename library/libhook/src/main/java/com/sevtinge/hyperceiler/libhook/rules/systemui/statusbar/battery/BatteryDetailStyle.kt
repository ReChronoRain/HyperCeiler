// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.battery

/** 采样线程和状态栏共用的只读样式。 */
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
    val fixCurrentRatio: Boolean
) {
    // 顺序、单位和电流倍率只改变读数，保留当前字体与布局。
    fun needsLayout(previous: BatteryDetailStyle): Boolean =
        copy(
            reverseOrder = previous.reverseOrder,
            hideUnit = previous.hideUnit,
            fixCurrentRatio = previous.fixCurrentRatio
        ) != previous

    fun currentMilliAmps(raw: Int): Int = -Math.round(raw / if (fixCurrentRatio) 1f else 1000f)

    companion object {
        private const val PREF_KEY_PREFIX = "prefs_key_"
        private const val PREFIX = "system_ui_statusbar_battery_detail_"
        private val fields = setOf(
            "content", "hide_unit", "reverse_order", "single_row", "font_size_enable",
            "font_size", "spacing_margin", "bold", "align", "fixed_width",
            "left_margin", "right_margin", "vertical_offset_v2", "fix_current_ratio"
        )

        fun observes(key: String?): Boolean {
            if (key == null) return true // 清空配置后恢复默认值。
            val name = key.removePrefix(PREF_KEY_PREFIX)
            return name.startsWith(PREFIX) && name.substring(PREFIX.length) in fields
        }

        fun read(
            flag: (String) -> Boolean,
            integer: (String, Int) -> Int,
            choice: (String, Int) -> Int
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
            flag(PREFIX + "fix_current_ratio")
        )

        // 缺少的设置沿用 XML 默认值。类型或范围异常时保留上一份完整样式。
        fun fromSnapshot(values: Map<String, *>): BatteryDetailStyle? {
            var valid = true
            fun <T> checked(value: T?, fallback: T): T {
                if (value == null) valid = false
                return value ?: fallback
            }
            val next = read(
                flag = { key ->
                    val value = values[PREF_KEY_PREFIX + key]
                    if (value == null) false else checked(value as? Boolean, false)
                },
                integer = { key, default ->
                    val value = values[PREF_KEY_PREFIX + key]
                    if (value == null) default else checked(value as? Int, default)
                },
                choice = { key, default ->
                    val value = values[PREF_KEY_PREFIX + key]
                    if (value == null) default else checked((value as? String)?.toIntOrNull(), default)
                }
            )
            return next.takeIf {
                valid && it.content in 1..5 && it.hideUnit in 0..3 && it.align in 1..4 &&
                    it.fontSize in 8..40 && it.lineSpacing in 14..22 && it.fixedWidth in 10..150 &&
                    it.leftMargin in 0..16 && it.rightMargin in 0..16 && it.verticalOffset in 0..80
            }
        }
    }
}
