// SPDX-License-Identifier: AGPL-3.0-or-later
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.HeaderClockSizeOS4
import kotlin.math.abs

// Public primitive JVM fields, matching NotificationHeaderExpandController.
class HeaderClockFixture(
    var dpi: Int = 523,
    @JvmField var shadeHeaderNotificationClockTextSize: Int = 157,
    @JvmField var statusBarClockSize: Int = 46,
    @JvmField var bigTimeSize: Int = shadeHeaderNotificationClockTextSize,
) {
    @JvmField var clockScale = statusBarClockSize.toFloat() / bigTimeSize
    @JvmField var clockScaleEnlarge = bigTimeSize.toFloat() / statusBarClockSize

    fun expect(expanded: Int, collapsed: Int, big: Int = expanded) {
        check(shadeHeaderNotificationClockTextSize == expanded) {
            "shadeHeaderNotificationClockTextSize = $shadeHeaderNotificationClockTextSize, expected $expanded"
        }
        check(bigTimeSize == big) { "bigTimeSize = $bigTimeSize, expected $big" }
        check(statusBarClockSize == collapsed) { "statusBarClockSize changed to $statusBarClockSize" }
        check(abs(clockScale - collapsed.toFloat() / big) < 1e-6f) { "clockScale = $clockScale" }
        check(abs(clockScaleEnlarge - big.toFloat() / collapsed) < 1e-6f) {
            "clockScaleEnlarge = $clockScaleEnlarge"
        }
    }
}

class IncompleteHeaderClockFixture {
    @JvmField var shadeHeaderNotificationClockTextSize = 157
    @JvmField var bigTimeSize = 157
    @JvmField var statusBarClockSize = 46
    @JvmField var clockScale = 46f / 157f
    // clockScaleEnlarge is absent. Reject before writing any other field.
    fun expectUntouched() {
        check(shadeHeaderNotificationClockTextSize == 157 && bigTimeSize == 157)
        check(statusBarClockSize == 46 && clockScale == 46f / 157f)
    }
}

fun testHeaderClockSizeOS4() {
    val sizes = HeaderClockSizeOS4 { ((it as? HeaderClockFixture)?.dpi ?: 523) / 160f }
    val first = HeaderClockFixture()
    sizes.track(first, 34)
    first.expect(111, 46)
    sizes.track(first, 34)
    sizes.refresh(36)
    first.expect(118, 46)
    sizes.track(first, 40)
    first.expect(131, 46)
    sizes.refresh(50)
    first.expect(157, 46)

    // A controller observed while disabled must still receive later preference changes.
    val second = HeaderClockFixture(480, 144, 42)
    sizes.track(second, 50)
    second.expect(144, 42)
    sizes.refresh(34)
    first.expect(111, 46)
    second.expect(102, 42)
    sizes.refresh(0)
    first.expect(157, 46)
    second.expect(144, 42)
    sizes.refresh(34)
    sizes.track(first, -1)
    first.expect(157, 46)
    second.expect(102, 42)

    // The OEM reloads its resources in place. Restoration must use the new values.
    sizes.track(first, 34)
    first.dpi = 400
    first.shadeHeaderNotificationClockTextSize = 120
    first.bigTimeSize = 120
    first.statusBarClockSize = 35
    first.clockScale = 35f / 120f
    first.clockScaleEnlarge = 120f / 35f
    sizes.track(first, 34)
    first.expect(85, 35)
    sizes.refresh(50)
    first.expect(120, 35)
    second.expect(144, 42)

    val partial = IncompleteHeaderClockFixture()
    val flip = HeaderClockFixture(bigTimeSize = 46)
    sizes.track(partial, 34)
    sizes.track(flip, 34)
    partial.expectUntouched()
    flip.expect(157, 46, 46)
    sizes.refresh(40)
    first.expect(100, 35)
    second.expect(120, 42)
    partial.expectUntouched()
    flip.expect(157, 46, 46)
    sizes.refresh(-1)
    first.expect(120, 35)
    second.expect(144, 42)
    partial.expectUntouched()
    flip.expect(157, 46, 46)

    // onConfigChanged can replace the resource sizes before updating bigTimeSize.
    val changing = HeaderClockFixture()
    sizes.track(changing, 34)
    changing.dpi = 480
    changing.shadeHeaderNotificationClockTextSize = 144
    changing.statusBarClockSize = 42
    sizes.track(changing, 34)
    changing.expect(102, 42)
    sizes.refresh(50)
    changing.expect(144, 42)

    // A controller switching to a cover clock retains the cover's own size and scales.
    sizes.track(first, 34)
    first.bigTimeSize = 35
    first.clockScale = 1f
    first.clockScaleEnlarge = 1f
    sizes.track(first, 34)
    first.expect(120, 35, 35)
    sizes.refresh(40)
    first.expect(120, 35, 35)
    changing.expect(120, 42)
    sizes.clear()
    sizes.refresh(34)
    first.expect(120, 35, 35)
    changing.expect(144, 42)
    second.expect(144, 42)
    println("HeaderClockSizeOS4 JVM checks passed")
}
