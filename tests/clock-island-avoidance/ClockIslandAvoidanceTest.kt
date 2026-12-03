package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.support

private var passedCount = 0

private fun test(name: String, block: () -> Unit) {
    block()
    passedCount++
    println("PASS $name")
}

private fun assertEquals(expected: Any?, actual: Any?, label: String = "") {
    check(expected == actual) {
        "${if (label.isNotEmpty()) "$label: " else ""}expected <$expected>, actual <$actual>"
    }
}

fun main() {
    test("hh:mm:ss progressive fallback") {
        assertEquals(
            listOf("hh:mm:ss", "hh:mm", "hh"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("hh:mm:ss")
        )
    }

    test("M/d EEEE HH:mm progressive fallback") {
        assertEquals(
            listOf("M/d EEEE HH:mm", "M/d EEEE HH", "M/d EEEE", "M/d", "M"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("M/d EEEE HH:mm")
        )
    }

    test("paired enclosures stay intact without dangling open brackets") {
        assertEquals(
            listOf("HH:mm (E)", "HH:mm", "HH"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("HH:mm (E)")
        )
        assertEquals(
            listOf("M/d (E) HH:mm", "M/d (E) HH", "M/d (E)", "M/d", "M"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("M/d (E) HH:mm")
        )
        assertEquals(
            listOf("HH:mm '（'E'）'", "HH:mm", "HH"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("HH:mm '（'E'）'")
        )
        assertEquals(
            listOf("(E) HH:mm", "(E) HH", "(E)"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("(E) HH:mm")
        )
    }

    test("MM月dd日 HH时mm分ss秒 keeps CJK unit suffixes attached") {
        assertEquals(
            listOf(
                "MM月dd日 HH时mm分ss秒",
                "MM月dd日 HH时mm分",
                "MM月dd日 HH时",
                "MM月dd日",
                "MM月"
            ),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("MM月dd日 HH时mm分ss秒")
        )
    }

    test("spaced CJK units stay attached while CJK multi-char words are not sliced") {
        assertEquals(
            listOf("M 月 d 日", "M 月"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("M 月 d 日")
        )
        assertEquals(
            listOf("yyyy 年 M 月 d 日", "yyyy 年 M 月", "yyyy 年"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("yyyy 年 M 月 d 日")
        )
        assertEquals(
            listOf("HH '时' mm '分' ss '秒'", "HH '时' mm '分'", "HH '时'"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("HH '时' mm '分' ss '秒'")
        )
        assertEquals(
            listOf("M/d 时间 HH:mm", "M/d 时间 HH", "M/d", "M"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("M/d 时间 HH:mm")
        )
        assertEquals(
            listOf("M/d 日期 HH:mm", "M/d 日期 HH", "M/d", "M"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("M/d 日期 HH:mm")
        )
        assertEquals(
            listOf("M/d 周末 HH:mm", "M/d 周末 HH", "M/d", "M"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("M/d 周末 HH:mm")
        )
    }

    test("weekday prefix 周E stays with E while suffix w周 attaches to w") {
        assertEquals(
            listOf("M 月 d 日 周E", "M 月 d 日", "M 月"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("M 月 d 日 周E")
        )
        assertEquals(
            listOf("M月d日星期E", "M月d日", "M月"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("M月d日星期E")
        )
        assertEquals(
            listOf("第w周 HH:mm", "第w周 HH", "第w周"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("第w周 HH:mm")
        )
        assertEquals(
            listOf("第 w 周 HH:mm", "第 w 周 HH", "第 w 周"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("第 w 周 HH:mm")
        )
    }

    test("yyyyMd and mixed-letter pattern aaH split per field change") {
        assertEquals(
            listOf("yyyyMd", "yyyyM", "yyyy"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("yyyyMd")
        )
        assertEquals(
            listOf("aaH:mm", "aaH", "aa"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("aaH:mm")
        )
    }

    test("quoted separator punctuation, escaped apostrophe, and leading literal preserve time") {
        assertEquals(
            listOf("HH':'mm':'ss", "HH':'mm", "HH"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("HH':'mm':'ss")
        )
        assertEquals(
            listOf("HH'时'mm'分'ss'秒'", "HH'时'mm'分'", "HH'时'"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("HH'时'mm'分'ss'秒'")
        )
        assertEquals(
            listOf("'Time:' HH:mm:ss", "'Time:' HH:mm", "'Time:' HH"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("'Time:' HH:mm:ss")
        )
        assertEquals(
            listOf("HH '' mm", "HH"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("HH '' mm")
        )
        assertEquals(
            listOf("'OnlyLabel'"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("'OnlyLabel'")
        )
    }

    test("double-line formats keep independent per-line fallback chains") {
        val chains = ClockIslandAvoidancePolicy.buildPerLineFallbacks("M/d EEEE HH:mm\nM/d (E)")
        assertEquals(2, chains.size)
        assertEquals(
            listOf("M/d EEEE HH:mm", "M/d EEEE HH", "M/d EEEE", "M/d", "M"),
            chains[0]
        )
        assertEquals(listOf("M/d (E)", "M/d", "M"), chains[1])
    }

    test("unquoted seconds ignores literal 's' inside single quotes") {
        assertEquals(true, ClockIslandAvoidancePolicy.hasUnquotedSeconds("hh:mm:ss"))
        assertEquals(true, ClockIslandAvoidancePolicy.hasUnquotedSeconds("HH:mm:s"))
        assertEquals(false, ClockIslandAvoidancePolicy.hasUnquotedSeconds("M/d EEEE HH:mm"))
        assertEquals(false, ClockIslandAvoidancePolicy.hasUnquotedSeconds("'sec' HH:mm"))
        assertEquals(false, ClockIslandAvoidancePolicy.hasUnquotedSeconds("'It''s' HH:mm"))
        assertEquals(true, ClockIslandAvoidancePolicy.hasUnquotedSeconds("'sec' HH:mm:ss"))
        assertEquals(true, ClockIslandAvoidancePolicy.hasUnquotedSeconds("HH:mm ''ss''"))
    }

    test("LTR and RTL steady-state geometry handles translationX and padding") {
        // LTR: steadyLeft = 40 - 0 = 40; islandLeft = 172, padding = 12 => avail = 120
        assertEquals(
            120,
            ClockIslandAvoidancePolicy.computeAvailableWidthPx(
                isRtl = false,
                clockLeftPx = 40,
                clockWidthPx = 150,
                translationX = 0f,
                islandLeftPx = 172,
                islandRightPx = 400,
                paddingPx = 12
            )
        )
        // LTR with IslandStretchAnimation shift (-tx): tx=18 -> steadyLeft = 40 - 18 = 22 => avail = 172-12-22 = 138
        assertEquals(
            138,
            ClockIslandAvoidancePolicy.computeAvailableWidthPx(
                isRtl = false,
                clockLeftPx = 40,
                clockWidthPx = 150,
                translationX = 18f,
                islandLeftPx = 172,
                islandRightPx = 400,
                paddingPx = 12
            )
        )
        // LTR with island wholly left of clock => null (no constraint)
        assertEquals(
            null,
            ClockIslandAvoidancePolicy.computeAvailableWidthPx(
                isRtl = false,
                clockLeftPx = 120,
                clockWidthPx = 80,
                translationX = 0f,
                islandLeftPx = 10,
                islandRightPx = 100,
                paddingPx = 12
            )
        )
        // RTL: steadyRight = (900 + 100) - 0 = 1000; islandRight = 860, padding = 12 => avail = 128
        assertEquals(
            128,
            ClockIslandAvoidancePolicy.computeAvailableWidthPx(
                isRtl = true,
                clockLeftPx = 900,
                clockWidthPx = 100,
                translationX = 0f,
                islandLeftPx = 600,
                islandRightPx = 860,
                paddingPx = 12
            )
        )
        // Full coverage clamps available width to 0 instead of negative
        assertEquals(
            0,
            ClockIslandAvoidancePolicy.computeAvailableWidthPx(
                isRtl = false,
                clockLeftPx = 50,
                clockWidthPx = 100,
                translationX = 0f,
                islandLeftPx = 40,
                islandRightPx = 300,
                paddingPx = 12
            )
        )
    }

    test("progressive fallback pick matches user example M/d EEEE HH:mm -> M/d EEEE") {
        val widths = floatArrayOf(220f, 185f, 140f, 60f, 30f)
        assertEquals(2, ClockIslandAvoidancePolicy.selectBestLevel(widths, 0, 165, 6f))
        assertEquals(4, ClockIslandAvoidancePolicy.selectBestLevel(widths, 2, 0, 6f))
    }

    test("hysteresis prevents flip-flop recovery when margin is within 2dp slack") {
        val widths = floatArrayOf(120f, 80f, 45f)
        assertEquals(1, ClockIslandAvoidancePolicy.selectBestLevel(widths, 1, 123, 6f))
        assertEquals(0, ClockIslandAvoidancePolicy.selectBestLevel(widths, 1, 126, 6f))
        assertEquals(0, ClockIslandAvoidancePolicy.selectBestLevel(widths, 2, null, 6f))
    }

    test("vertical overlap rejects non-intersecting heights") {
        assertEquals(true, ClockIslandAvoidancePolicy.rectsVerticallyOverlap(10, 50, 15, 45))
        assertEquals(false, ClockIslandAvoidancePolicy.rectsVerticallyOverlap(10, 50, 50, 90))
        assertEquals(false, ClockIslandAvoidancePolicy.rectsVerticallyOverlap(50, 90, 10, 50))
    }

    test("extra custom quotes, zh punctuation, and RTL negative translationX") {
        assertEquals(
            listOf("HH:mm 'CST'", "HH:mm", "HH"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("HH:mm 'CST'")
        )
        assertEquals(
            listOf("HH:mm (周E)", "HH:mm", "HH"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("HH:mm (周E)")
        )
        assertEquals(
            listOf("M月d日，HH:mm", "M月d日，HH", "M月d日", "M月"),
            ClockIslandAvoidancePolicy.buildSingleLineFallbacks("M月d日，HH:mm")
        )
        // RTL with IslandStretchAnimation tx = -18 -> steadyRight = 1000 - (-18) = 1018; avail = 1018 - (860 + 12) = 146
        assertEquals(
            146,
            ClockIslandAvoidancePolicy.computeAvailableWidthPx(
                isRtl = true,
                clockLeftPx = 900,
                clockWidthPx = 100,
                translationX = -18f,
                islandLeftPx = 600,
                islandRightPx = 860,
                paddingPx = 12
            )
        )
    }

    println("Clock island avoidance: $passedCount passed")
}
