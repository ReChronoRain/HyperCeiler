package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.support

private var passedCount = 0

private const val FORMAT_HM = "HH:mm"
private const val FORMAT_HMS = "HH:mm:ss"
private const val FORMAT_DATE_WEEKDAY_HM = "M/d EEEE HH:mm"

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

private fun assertSingleFallbacks(line: String, vararg trimmedTail: String) {
    assertEquals(listOf(line, *trimmedTail), ClockIslandAvoidancePolicy.buildSingleLineFallbacks(line))
}

private fun testBasicAndEnclosureFallbacks() {
    test("12h seconds progressive fallback") {
        assertSingleFallbacks("hh:mm:ss", "hh:mm", "hh")
    }
    test("date weekday time progressive fallback") {
        assertSingleFallbacks(FORMAT_DATE_WEEKDAY_HM, "M/d EEEE HH", "M/d EEEE", "M/d", "M")
    }
    test("paired enclosures stay intact without dangling open brackets") {
        assertSingleFallbacks("$FORMAT_HM (E)", FORMAT_HM, "HH")
        assertSingleFallbacks("M/d (E) $FORMAT_HM", "M/d (E) HH", "M/d (E)", "M/d", "M")
        assertSingleFallbacks("$FORMAT_HM '（'E'）'", FORMAT_HM, "HH")
        assertSingleFallbacks("(E) $FORMAT_HM", "(E) HH", "(E)")
    }
    test("adjacent and mixed-letter patterns split per field change") {
        assertSingleFallbacks("yyyyMd", "yyyyM", "yyyy")
        assertSingleFallbacks("aaH:mm", "aaH", "aa")
    }
}

private fun testCjkAndWeekdayFallbacks() {
    test("attached CJK unit suffixes stay grouped") {
        assertSingleFallbacks("MM月dd日 HH时mm分ss秒", "MM月dd日 HH时mm分", "MM月dd日 HH时", "MM月dd日", "MM月")
    }
    test("spaced CJK units attach while multi-char words are not sliced") {
        assertSingleFallbacks("M 月 d 日", "M 月")
        assertSingleFallbacks("yyyy 年 M 月 d 日", "yyyy 年 M 月", "yyyy 年")
        assertSingleFallbacks("HH '时' mm '分' ss '秒'", "HH '时' mm '分'", "HH '时'")
        assertSingleFallbacks("M/d 时间 $FORMAT_HM", "M/d 时间 HH", "M/d", "M")
        assertSingleFallbacks("M/d 日期 $FORMAT_HM", "M/d 日期 HH", "M/d", "M")
        assertSingleFallbacks("M/d 周末 $FORMAT_HM", "M/d 周末 HH", "M/d", "M")
    }
    test("weekday prefix stays with weekday while suffix attaches to week") {
        assertSingleFallbacks("M 月 d 日 周E", "M 月 d 日", "M 月")
        assertSingleFallbacks("M月d日星期E", "M月d日", "M月")
        assertSingleFallbacks("第w周 $FORMAT_HM", "第w周 HH", "第w周")
        assertSingleFallbacks("第 w 周 $FORMAT_HM", "第 w 周 HH", "第 w 周")
    }
}

private fun testQuotesAndMultiLine() {
    test("quoted punctuation, escaped quote, and leading literal preserve time") {
        assertSingleFallbacks("HH':'mm':'ss", "HH':'mm", "HH")
        assertSingleFallbacks("HH'时'mm'分'ss'秒'", "HH'时'mm'分'", "HH'时'")
        assertSingleFallbacks("'Time:' $FORMAT_HMS", "'Time:' $FORMAT_HM", "'Time:' HH")
        assertSingleFallbacks("HH '' mm", "HH")
        assertSingleFallbacks("'OnlyLabel'")
    }
    test("custom quotes and zh punctuation fallback cleanly") {
        assertSingleFallbacks("$FORMAT_HM 'CST'", FORMAT_HM, "HH")
        assertSingleFallbacks("$FORMAT_HM (周E)", FORMAT_HM, "HH")
        assertSingleFallbacks("M月d日，$FORMAT_HM", "M月d日，HH", "M月d日", "M月")
    }
    test("double-line formats keep independent per-line fallback chains") {
        val chains = ClockIslandAvoidancePolicy.buildPerLineFallbacks("$FORMAT_DATE_WEEKDAY_HM\nM/d (E)")
        assertEquals(2, chains.size)
        assertEquals(listOf(FORMAT_DATE_WEEKDAY_HM, "M/d EEEE HH", "M/d EEEE", "M/d", "M"), chains[0])
        assertEquals(listOf("M/d (E)", "M/d", "M"), chains[1])
    }
}

private fun testSecondsAndOverlap() {
    test("unquoted seconds ignores literal s inside single quotes") {
        assertEquals(true, ClockIslandAvoidancePolicy.hasUnquotedSeconds(FORMAT_HMS))
        assertEquals(true, ClockIslandAvoidancePolicy.hasUnquotedSeconds("$FORMAT_HM:s"))
        assertEquals(false, ClockIslandAvoidancePolicy.hasUnquotedSeconds(FORMAT_DATE_WEEKDAY_HM))
        assertEquals(false, ClockIslandAvoidancePolicy.hasUnquotedSeconds("'sec' $FORMAT_HM"))
        assertEquals(false, ClockIslandAvoidancePolicy.hasUnquotedSeconds("'It''s' $FORMAT_HM"))
        assertEquals(true, ClockIslandAvoidancePolicy.hasUnquotedSeconds("'sec' $FORMAT_HMS"))
        assertEquals(true, ClockIslandAvoidancePolicy.hasUnquotedSeconds("$FORMAT_HM ''ss''"))
    }
    test("vertical overlap rejects non-intersecting heights") {
        assertEquals(true, ClockIslandAvoidancePolicy.rectsVerticallyOverlap(10, 50, 15, 45))
        assertEquals(false, ClockIslandAvoidancePolicy.rectsVerticallyOverlap(10, 50, 50, 90))
        assertEquals(false, ClockIslandAvoidancePolicy.rectsVerticallyOverlap(50, 90, 10, 50))
    }
}

private fun testGeometryAndHysteresis() {
    test("LTR and RTL steady-state geometry handles translationX and padding") {
        val island = IslandHorizontalBounds(leftPx = 172, rightPx = 400, paddingPx = 12)
        val ltrBase = ClockAnchorBounds(isRtl = false, leftPx = 40, widthPx = 150, translationX = 0f)
        assertEquals(120, ClockIslandAvoidancePolicy.computeAvailableWidthPx(ltrBase, island))
        assertEquals(
            138,
            ClockIslandAvoidancePolicy.computeAvailableWidthPx(ltrBase.copy(translationX = 18f), island)
        )
        assertEquals(
            null,
            ClockIslandAvoidancePolicy.computeAvailableWidthPx(
                ClockAnchorBounds(isRtl = false, leftPx = 120, widthPx = 80, translationX = 0f),
                IslandHorizontalBounds(leftPx = 10, rightPx = 100, paddingPx = 12)
            )
        )
        val rtlIsland = IslandHorizontalBounds(leftPx = 600, rightPx = 860, paddingPx = 12)
        val rtlBase = ClockAnchorBounds(isRtl = true, leftPx = 900, widthPx = 100, translationX = 0f)
        assertEquals(128, ClockIslandAvoidancePolicy.computeAvailableWidthPx(rtlBase, rtlIsland))
        assertEquals(
            146,
            ClockIslandAvoidancePolicy.computeAvailableWidthPx(rtlBase.copy(translationX = -18f), rtlIsland)
        )
        assertEquals(
            0,
            ClockIslandAvoidancePolicy.computeAvailableWidthPx(
                ClockAnchorBounds(isRtl = false, leftPx = 50, widthPx = 100, translationX = 0f),
                IslandHorizontalBounds(leftPx = 40, rightPx = 300, paddingPx = 12)
            )
        )
    }
    test("progressive fallback pick and hysteresis prevent flip-flop recovery") {
        val sampleWidths = floatArrayOf(220f, 185f, 140f, 60f, 30f)
        assertEquals(2, ClockIslandAvoidancePolicy.selectBestLevel(sampleWidths, 0, 165, 6f))
        assertEquals(4, ClockIslandAvoidancePolicy.selectBestLevel(sampleWidths, 2, 0, 6f))

        val tightWidths = floatArrayOf(120f, 80f, 45f)
        assertEquals(1, ClockIslandAvoidancePolicy.selectBestLevel(tightWidths, 1, 123, 6f))
        assertEquals(0, ClockIslandAvoidancePolicy.selectBestLevel(tightWidths, 1, 126, 6f))
        assertEquals(0, ClockIslandAvoidancePolicy.selectBestLevel(tightWidths, 2, null, 6f))
    }
}

/** Runs all host unit tests for status bar clock Super Island avoidance. */
fun main() {
    testBasicAndEnclosureFallbacks()
    testCjkAndWeekdayFallbacks()
    testQuotesAndMultiLine()
    testSecondsAndOverlap()
    testGeometryAndHysteresis()
    println("Clock island avoidance: $passedCount passed")
}
