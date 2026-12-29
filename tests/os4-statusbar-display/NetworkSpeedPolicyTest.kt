// SPDX-License-Identifier: AGPL-3.0-or-later
// Compile together with NetworkSpeedPolicy.kt and pass the indicator XML as the only argument.
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.network

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

fun main(args: Array<String>) {
    val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(args.single()))
    val nodes = doc.getElementsByTagName("*")
    val slow = (0 until nodes.length).map { nodes.item(it) as Element }.single {
        it.getAttribute("android:key") == "prefs_key_system_ui_statusbar_network_speed_hide_slow"
    }
    check(slow.tagName == "SeekBarPreferenceCompat" || slow.tagName == "fan.preference.SeekBarPreferenceCompat")
    val default = slow.getAttribute("app:defaultValue").toInt()
    val min = slow.getAttribute("app:minValue").toInt()
    val max = slow.getAttribute("app:maxValue").toInt()
    check(NetworkSpeedPolicy.DEFAULT_KIB == default && default == 64)
    check(NetworkSpeedPolicy.thresholdBytes(Int.MIN_VALUE) == min * 1024L)
    check(NetworkSpeedPolicy.thresholdBytes(Int.MAX_VALUE) == max * 1024L)
    for (k in min..max) check(NetworkSpeedPolicy.thresholdBytes(k) == k * 1024L)

    val arrows = listOf(
        listOf("", "", "", ""), listOf("", "", "", ""),
        listOf("△", "▲", "▽", "▼"), listOf(" ▵", " ▴", " ▿", " ▾"),
        listOf(" ☖", " ☗", " ⛉", " ⛊"), listOf("↑", "↑", "↓", "↓"),
        listOf("⇧", "⇧", "⇩", "⇩")
    )
    for ((icon, expected) in arrows.withIndex()) {
        check(expected == listOf(true, false).flatMap { upload ->
            listOf(true, false).map { slow -> NetworkSpeedPolicy.arrow(icon, upload, slow) }
        })
    }

    var cases = 0
    for (k in listOf(min, default, max)) {
        val threshold = NetworkSpeedPolicy.thresholdBytes(k)
        val values = listOf(0L, threshold / 2, threshold - 1, threshold, threshold + 1)
        for (tx in values) for (rx in values) for (style in 0..5) {
            for (hide in listOf(true, false)) for (together in listOf(true, false)) {
                var requests = 0
                val result = NetworkSpeedPolicy.render(
                    style, tx, rx, threshold, hide, together,
                    total = { sum -> requests++; check(sum == tx + rx); "T" }
                ) { rate, upload, slowRate ->
                    requests++
                    check(rate == if (upload) tx else rx)
                    check(slowRate == (rate < threshold))
                    if (upload) "U" else "D"
                }
                val expected = if (style == 3 || style == 4) {
                    val bothHidden = hide && maxOf(tx, rx) < threshold
                    val showUp = !hide || together || tx >= threshold
                    val showDown = !hide || together || rx >= threshold
                    when {
                        bothHidden -> ""
                        showUp && showDown -> if (style == 3) "U D" else "U\nD"
                        showUp -> if (style == 3) "U" else "U\n"
                        else -> if (style == 3) "D" else "\nD"
                    }
                } else when {
                    hide && tx + rx < threshold -> ""
                    style == 1 || style == 2 -> "T"
                    else -> null
                }
                check(result == expected)
                check(requests == expected.orEmpty().count { it.isLetter() })
                cases++
            }
        }
    }
    println("PASS $cases speed cases, slider $min..$max, missing key $default KiB/s")
}
