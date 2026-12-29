// SPDX-License-Identifier: AGPL-3.0-or-later
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.PowerRankDuration

fun testPowerRankDuration() {
    val row = "23.10 mAh | 1.32%"
    fun render(ms: Long) = PowerRankDuration.append(row, 6, ms)
    check(render(-1) == null && render(0) == null)
    check(render(1) == "$row | CPU <1s")
    check(render(999) == "$row | CPU <1s")
    check(render(1000) == "$row | CPU 0:00:01")
    check(render(60_000) == "$row | CPU 0:01:00")
    check(render(3_661_987) == "$row | CPU 1:01:01")
    check(render(90_061_000) == "$row | CPU 25:01:01")
    for (type in 0..11) if (type != 6) check(PowerRankDuration.append(row, type, 1000) == null)
    for (v in listOf("", "1.32%", " | 2%", "23 mAh | ", "23 mAh | 4", "CPU 3 | 4%",
        "23 mAh | 3 min | 4%", render(1234)!!)) {
        check(PowerRankDuration.append(v, 6, 1234) == null)
    }
    val localized = "٢٣٫١ ملي أمبير | ١٫٣٢٪"
    check(PowerRankDuration.append(localized, 6, 5000) == "$localized | CPU 0:00:05")
}
