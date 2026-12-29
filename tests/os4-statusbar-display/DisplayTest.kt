// SPDX-License-Identifier: AGPL-3.0-or-later
import android.graphics.*
import android.view.View
import android.widget.TextView
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.battery.BatteryDisplayOS4
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.battery.BatteryDetailStyle
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.ClockSlotsOS4
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.ClockLineAlignment
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.ClockTextSizeOverride
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.ClockTypography
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*

private class Hollow {
    val textPaint = Paint(17f)
    val hollowTextPaint = Paint(13f)
    fun onDraw(canvas: Canvas) {}
}
private class Icon {
    var mCharging = true
    var mQuickCharging = true
    fun onDarkChangeInternal() {}
    fun clearTint() {}
}
private class Meter : View() {
    val mBatteryDigitalView = View(4, 28).also { it.parent = this }
    val mBatteryPercentContainer = View(30, 69).also { it.parent = this }
    val mBatteryPercentView = TextView()
    val mBatteryPercentMarkView = TextView()
    val mBatteryChargingView = View()
    val mBatteryIconView = Icon()
    val mHollowBatteryIconView = Hollow()
    var mBatteryStyle = 3
    fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {}
    fun onBatteryStyleChanged(style: Int) {}
    fun onChanged(enabled: Boolean) {}
    fun updateChargeAndText() {}
    fun updateAll() {}
    fun emit(name: String, skipped: Boolean = false, failed: Boolean = false) =
        after.getValue(name)(Param(this, skipped, failed))
}

private fun testStyleRefresh() {
    // Real 523 dpi meter geometry, followed by a density change and a return
    // to the original density. updateAll resets the OEM fonts and mark padding.
    for (hideMark in listOf(false, true)) {
        val meter = Meter()
        val digits = meter.mBatteryPercentView
        val mark = meter.mBatteryPercentMarkView
        if (hideMark) BatteryDisplayOS4.installVisibility(Meter::class.java, false, false, true, false) { throw it }
        BatteryDisplayOS4.installSwap(Meter::class.java)
        val style = BatteryDisplayOS4.TextStyle(18f, 12f, true, hideMark, 8, 6, 16, 11)
        BatteryDisplayOS4.installText(Meter::class.java, style) { throw it }
        for (dpi in listOf(523, 480, 523)) {
            digits.density = dpi / 160f
            mark.density = digits.density
            repeat(3) {
                digits.size = 12.5f
                digits.typeface = null
                mark.size = 10f
                mark.setPaddingRelative(0, 3, 0, 0)
                meter.emit("updateAll")
                check(digits.typeface === Typeface.DEFAULT_BOLD && digits.size == 18f)
                val end = if (dpi == 523) 10 else 9
                check(digits.paddingStart == if (dpi == 523) 13 else 12)
                check(digits.paddingTop == if (dpi == 523) 7 else 6)
                check(digits.paddingEnd == if (hideMark) end else 0)
                if (hideMark) check(mark.visibility == View.GONE)
                else check(mark.size == 12f && mark.paddingTop == -3 && mark.paddingEnd == end)
                // Simulate an OEM relayout followed by a duplicate after-hook.
                val icon = meter.mBatteryDigitalView
                val text = meter.mBatteryPercentContainer
                icon.left = 0
                icon.right = 92
                text.left = 92
                text.right = if (hideMark) 213 else 248
                val width = text.width
                repeat(2) { meter.emit("onLayout") }
                check(text.left == 0 && text.width == width && icon.left == width && icon.width == 92)
            }
        }
        after.clear()
    }
    println("PASS external style refresh, density round-trip, hidden mark and repeated container swap")
}

private fun testExternalText() {
    val meter = Meter()
    val number = meter.mBatteryPercentView
    val symbol = meter.mBatteryPercentMarkView
    val style = BatteryDisplayOS4.TextStyle(15f, 9f, true, false, 4, 6, 10, 27)
    BatteryDisplayOS4.installText(Meter::class.java, style) { throw it }
    symbol.paddingTop = 7
    meter.emit("updateAll", failed = true)
    check(number.size == 10f && symbol.paddingTop == 7)
    meter.mBatteryStyle = 1
    meter.mBatteryPercentContainer.visibility = View.GONE
    repeat(5) { meter.emit("updateAll") }
    check(meter.mBatteryPercentContainer.visibility == View.GONE)
    check(number.size == 15f && symbol.size == 9f)
    check(number.paddingStart == 6 && number.paddingTop == -3 && number.paddingEnd == 0)
    check(symbol.paddingTop == 7 && symbol.paddingEnd == 9)
    check(number.typeface === Typeface.DEFAULT_BOLD)
    meter.mBatteryStyle = 3
    number.typeface = null
    meter.emit("onChanged")
    check(number.typeface === Typeface.DEFAULT_BOLD)

    for (hideMark in listOf(false, true)) {
        after.clear()
        val next = BatteryDisplayOS4.TextStyle(7.5f, 7.5f, false, hideMark, 0, 4, 12, 13)
        if (hideMark) BatteryDisplayOS4.installVisibility(Meter::class.java, false, false, true, false) { throw it }
        BatteryDisplayOS4.installText(Meter::class.java, next) { throw it }
        val fresh = Meter()
        fresh.mBatteryPercentMarkView.paddingTop = 11
        fresh.emit("updateAll")
        check(fresh.mBatteryPercentView.size == 10f && fresh.mBatteryPercentView.typeface == null)
        check(fresh.mBatteryPercentView.paddingEnd == if (hideMark) 6 else 0)
        check(fresh.mBatteryPercentMarkView.paddingTop == if (hideMark) 11 else 0)
        check(fresh.mBatteryPercentMarkView.visibility == if (hideMark) View.GONE else View.VISIBLE)
    }
    after.clear()
    println("PASS external digits and mark sizes, independent offsets, OEM padding, bold renewal and hidden mark")
}

private fun testDetailStyle() {
    val prefix = "prefs_key_system_ui_statusbar_battery_detail_"
    fun snapshot(vararg entries: Pair<String, Any>) =
        BatteryDetailStyle.fromSnapshot(entries.associate { (name, value) -> prefix + name to value })
    val defaults = checkNotNull(snapshot())
    check(defaults == BatteryDetailStyle(1, 0, false, false, false, 13, 16, false, 1, 10, 0, 0, 40, false, false, false, 2,
        0, BatteryDetailStyle.BOARD_SENSOR_TEMP_PATH, false, false))
    check(BatteryDetailStyle.observes(null))
    for (name in listOf("at_right", "enable", "content_backup", "foo", "update_spacing_backup")) {
        check(!BatteryDetailStyle.observes(prefix + name))
    }
    val options = arrayOf(
        "content" to "4", "reverse_order" to true, "hide_unit" to "2", "single_row" to true,
        "font_size_enable" to true, "font_size" to 18, "spacing_margin" to 22, "bold" to true,
        "align" to "4", "fixed_width" to 36, "left_margin" to 1, "right_margin" to 16,
        "vertical_offset_v2" to 70, "temp_decimal" to true, "fix_current_ratio" to true,
        "in_charge" to true, "update_spacing" to 1,
        "temp_source" to "4", "custom_temp_path" to "custom", "positive" to true, "watt_positive" to true
    )
    for ((key, value) in options) {
        check(BatteryDetailStyle.observes(prefix + key))
        check(BatteryDetailStyle.observes((prefix + key).removePrefix("prefs_key_")))
        val changed = checkNotNull(snapshot(key to value))
        check(changed != defaults)
        check(changed.needsLayout(defaults) == (key !in listOf(
            "reverse_order", "hide_unit", "temp_decimal", "fix_current_ratio", "in_charge", "update_spacing",
            "temp_source", "custom_temp_path", "positive", "watt_positive"
        )))
        check(changed.needsLayout(defaults) == defaults.needsLayout(changed))
    }
    val all = checkNotNull(snapshot(*options))
    check(all == BatteryDetailStyle(4, 2, true, true, true, 18, 22, true, 4, 36, 1, 16, 70, true, true, true, 1,
        4, "custom", true, true))
    check(defaults.intervalMs == 2000L && all.intervalMs == 1000L)
    check(checkNotNull(snapshot("update_spacing" to 10)).intervalMs == 10000L)
    for (mA in listOf(-2500, -999, 0, 999, 2500)) {
        check(defaults.currentMilliAmps(mA * 1000) == -mA)
        check(all.currentMilliAmps(mA) == -mA)
    }
    check(defaults.currentMilliAmps(-1200) == 1 && all.currentMilliAmps(-1200) == 1200)
    val stored = options.associate { it.first to it.second }
    check(all == BatteryDetailStyle.read(
        { stored.getValue(it.removePrefix(prefix.removePrefix("prefs_key_"))) as Boolean },
        { k, _ -> stored.getValue(k.substringAfter("battery_detail_")) as Int },
        { k, _ -> (stored.getValue(k.substringAfter("battery_detail_")) as String).toInt() },
        { k, _ -> stored.getValue(k.substringAfter("battery_detail_")) as String }
    ))
    for (bad in listOf(
        "fixed_width" to 9, "fixed_width" to 151, "content" to 4, "content" to "6",
        "hide_unit" to "bad", "font_size" to 41, "align" to "0", "left_margin" to -1,
        "right_margin" to 17, "vertical_offset_v2" to 81, "spacing_margin" to 13,
        "bold" to "true", "single_row" to 1, "temp_source" to "-1", "temp_source" to "5",
        "temp_source" to 3, "custom_temp_path" to false, "positive" to 1, "watt_positive" to "false",
        "temp_decimal" to "false", "fix_current_ratio" to 1, "in_charge" to "1",
        "update_spacing" to "2", "update_spacing" to 0, "update_spacing" to 11
    )) check(snapshot("reverse_order" to true, bad) == null)
    // A -> B -> A must produce a new revision even if the fields match again.
    val restored = checkNotNull(snapshot())
    check(defaults == restored && defaults !== restored)
    println("PASS battery detail defaults, 21 live keys, sampling intervals, current units, layout changes, invalid snapshots and reset")
}

private fun testClockSizeReset() {
    val sizes = ClockTextSizeOverride()
    val clock = TextView().apply { density = 523f / 160; size = 13.5f }
    val other = TextView().apply { size = 49f }
    sizes.apply(clock, -1f)
    check(clock.sizeWrites == 0)
    sizes.apply(clock, 10f)
    sizes.apply(clock, 10f)
    check(clock.size == 10f && clock.sizeWrites == 1)
    sizes.apply(other, 45f)
    sizes.apply(clock, 16f)
    sizes.apply(clock, -1f)
    sizes.apply(clock, -1f)
    check(clock.size == 13.5f && clock.sizeWrites == 3 && other.size == 45f)
    sizes.apply(other, -1f)
    check(other.size == 49f)

    sizes.apply(clock, 16f)
    clock.size = 14f
    sizes.apply(clock, 16f)
    sizes.apply(clock, -1f)
    check(clock.size == 14f)
    sizes.apply(clock, 10f)
    clock.size = 15f
    sizes.apply(clock, -1f)
    check(clock.size == 15f && clock.sizeWrites == 7)
    println("PASS per-view clock size reset, repeated preferences and external theme updates")
}

private fun testClockLineAlignment() {
    val align = ClockLineAlignment()
    val content = StringBuilder("AB\nCDEFGH")
    val clock = TextView().apply { text = content }
    val other = TextView().apply {
        textAlignment = 6
        text = content
        rebuildOnAlign = true
    }
    align.apply(clock, null)
    check(clock.textWrites == 1)
    for (next in listOf(2, 4, 3, 4, 2, 3)) {
        val before = clock.textWrites
        repeat(60) { align.apply(clock, next) }
        check(clock.text === content && clock.layout?.alignment == next)
        check(clock.textWrites == before + 1)
        align.apply(other, next)
        check(other.layout?.alignment == next && other.textWrites == 1)
    }
    align.apply(other, null)
    check(other.textAlignment == 6 && other.textWrites == 1)
    align.apply(clock, null)
    align.apply(clock, null)
    check(clock.textAlignment == 1 && clock.layout?.alignment == 1 && clock.textWrites == 8)

    val single = TextView()
    align.apply(single, 2)
    check(single.layout == null && single.textWrites == 0)
    single.text = "AB"
    align.apply(single, 4)
    check(single.textWrites == 1)
    single.textAlignment = 5
    align.apply(single, null)
    check(single.textAlignment == 5)
    align.apply(single, 2)
    single.textAlignment = 6
    align.apply(single, 3)
    align.apply(single, null)
    check(single.textAlignment == 6 && single.textWrites == 1)
    println("PASS clock alignment, unchanged lines, automatic relayout, per-view reset and external updates")
}

private fun testClockTypography() {
    val style = ClockTypography()
    val face = Typeface("theme", 475, true)
    val clock = TextView().apply { typeface = face }
    val other = TextView().apply { typeface = Typeface.DEFAULT_BOLD }
    repeat(60) {
        style.applyBold(clock, true)
        style.applyBold(other, it % 2 == 0)
    }
    val bold = checkNotNull(clock.typeface)
    check(bold.isBold && bold.isItalic && bold.family == "theme")
    check(clock.fontWrites == 2)
    check(other.typeface === Typeface.DEFAULT_BOLD && other.fontWrites == 1)
    repeat(60) { style.applyBold(clock, false) }
    check(clock.typeface === face && clock.fontWrites == 3)

    val inheriting = TextView()
    style.applyBold(inheriting, true)
    check(inheriting.typeface?.isBold == true)
    style.applyBold(inheriting, false)
    check(inheriting.typeface == null)
    style.applyBold(clock, true)
    val changed = Typeface("new")
    clock.typeface = changed
    style.applyBold(clock, true)
    check(clock.typeface?.family == "new")
    style.applyBold(clock, false)
    check(clock.typeface === changed)
    style.applyBold(clock, true)
    clock.typeface = face
    style.applyBold(clock, false)
    check(clock.typeface === face)

    clock.setLineSpacing(4f, 0.8f)
    repeat(60) {
        style.applySpacing(clock, 0.8f)
        style.applySpacing(other, 1f)
    }
    check(clock.lineSpacingExtra == 0f && clock.spacingWrites == 2 && other.spacingWrites == 0)
    style.applySpacing(clock, 1.2f)
    style.applySpacing(other, 0.7f)
    check(clock.lineSpacingMultiplier == 1.2f)
    repeat(60) { style.applySpacing(clock, null) }
    check(clock.lineSpacingExtra == 4f && clock.lineSpacingMultiplier == 0.8f && clock.spacingWrites == 4)
    check(other.lineSpacingMultiplier == 0.7f)
    other.setLineSpacing(2f, 0.7f)
    style.applySpacing(other, null)
    check(other.lineSpacingExtra == 2f && other.lineSpacingMultiplier == 0.7f)
    style.applySpacing(other, 1.1f)
    other.setLineSpacing(0f, 1.25f)
    style.applySpacing(other, 0.9f)
    style.applySpacing(other, null)
    check(other.lineSpacingExtra == 0f && other.lineSpacingMultiplier == 1.25f)
    println("PASS clock font family, weight, italic, spacing reset, theme updates and per-view ownership")
}

fun main() {
    testSignalSlotOrderOS4()
    testHeaderClockSizeOS4()
    testClockTypography()
    testClockLineAlignment()
    testClockSizeReset()
    lifecycle.checkDetailLifecycle()
    typography.checkTypography()
    readings.checkReadings()
    testDetailStyle()
    testStyleRefresh()
    testExternalText()
    check(ClockSlotsOS4.resolve("keyguard_clock") == null)
    check(ClockSlotsOS4.resolve("unknown") == null)
    check(ClockSlotsOS4.resolve("horizontal_date_time") == "date_time")
    for (name in listOf("clock", "big_time", "date_time", "pad_clock", "horizontal_time"))
        check(ClockSlotsOS4.resolve(name) == name)
    BatteryDisplayOS4.installSwap(Meter::class.java)
    val meter = Meter()
    val icon = meter.mBatteryDigitalView
    val text = meter.mBatteryPercentContainer
    meter.emit("onLayout", skipped = true)
    meter.emit("onLayout", failed = true)
    for (style in 0..2) {
        meter.mBatteryStyle = style
        meter.emit("onLayout")
    }
    meter.mBatteryStyle = 3
    text.visibility = View.GONE
    meter.emit("onLayout")
    check(icon.left == 4 && text.right == 69)
    text.visibility = View.VISIBLE
    repeat(2) { meter.emit("onLayout") }
    check(icon.left == 45 && icon.right == 69 && text.left == 4 && text.right == 43)
    meter.layoutDirection = View.LAYOUT_DIRECTION_RTL
    repeat(2) { meter.emit("onLayout") }
    check(icon.left == 4 && icon.right == 28 && text.left == 30 && text.right == 69)
    println("PASS clock slots, external battery placement, RTL, repeated layout and hidden/inner styles")

    fun install(icon: Boolean = false, percent: Boolean = false, mark: Boolean = false, charging: Boolean = false) {
        intercept.clear()
        BatteryDisplayOS4.installVisibility(Meter::class.java, icon, percent, mark, charging) { throw it }
    }
    install(mark = true)
    meter.emit("updateAll")
    check(meter.mBatteryPercentMarkView.visibility == View.GONE && text.visibility == View.VISIBLE)
    check(intercept.isEmpty())
    install(percent = true, charging = true)
    meter.emit("updateChargeAndText")
    check(text.visibility == View.GONE && meter.mBatteryChargingView.visibility == View.GONE)
    check(icon.visibility == View.VISIBLE)
    val hollow = meter.mHollowBatteryIconView
    val inner = meter.mBatteryIconView
    val failure = Exception("draw")
    for (throws in listOf(false, true)) {
        val drawn = runCatching {
            intercept.getValue("onDraw")(Chain(hollow) {
                check(hollow.textPaint.textSize == 0f && hollow.hollowTextPaint.textSize == 0f)
                if (throws) throw failure
                123
            })
        }
        check(if (throws) drawn.exceptionOrNull() === failure else drawn.getOrNull() == 123)
        check(hollow.textPaint.textSize == 17f && hollow.hollowTextPaint.textSize == 13f)
        for (method in listOf("clearTint", "onDarkChangeInternal")) {
            val tinted = runCatching {
                intercept.getValue(method)(Chain(inner) {
                    check(!inner.mCharging && !inner.mQuickCharging)
                    if (throws) throw failure
                    456
                })
            }
            check(if (throws) tinted.exceptionOrNull() === failure else tinted.getOrNull() == 456)
            check(inner.mCharging && inner.mQuickCharging)
        }
    }
    install(icon = true)
    meter.emit("onBatteryStyleChanged")
    check(icon.visibility == View.GONE && intercept.isEmpty())
    println("PASS container, mark, percentage and charging visibility, restoration after draw and exceptions")
}
