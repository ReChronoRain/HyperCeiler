/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.support

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure format tokenization, progressive fallback selection, and island collision geometry
 * for status bar clocks. Free of Android runtime dependencies for host-side JVM testing.
 */
internal object ClockIslandAvoidancePolicy {

    private val CJK_UNIT_SUFFIXES = charArrayOf(
        '年', '月', '日', '号', '號', '时', '時', '分', '秒', '点', '點', '周', '週', '刻'
    )

    private val QUOTED_LEADING_SEPS = charArrayOf(
        ':', '/', '-', '.', ' ', '\u00A0', '|', ',', '(', '（', '[', '【', '「', '《', '<'
    )

    private val CLOSING_ENCLOSURES = charArrayOf(
        ')', '）', ']', '】', '」', '》', '>'
    )

    private fun isAsciiPatternLetter(c: Char): Boolean = c in 'A'..'Z' || c in 'a'..'z'

    private fun isUnitFollowingBoundary(c: Char): Boolean =
        c.isWhitespace() || isAsciiPatternLetter(c) || c == '\'' ||
            c in QUOTED_LEADING_SEPS || c in CLOSING_ENCLOSURES ||
            c == '，' || c == '、' || c == '。' || c == '：' || c == '；'

    private fun shouldAttachCjkUnitToPrevious(
        line: String,
        index: Int,
        ch: Char,
        pendingSep: CharSequence
    ): Boolean {
        if (ch !in CJK_UNIT_SUFFIXES || !pendingSep.all { it.isWhitespace() }) {
            return false
        }
        val nextIdx = index + 1
        if (nextIdx < line.length) {
            val nextChar = line[nextIdx]
            if ((ch == '周' || ch == '週') && (nextChar == 'E' || nextChar == 'e')) {
                return false
            }
            if (pendingSep.isNotEmpty() && !isUnitFollowingBoundary(nextChar)) {
                return false
            }
        }
        return true
    }

    /**
     * Tokenizes a single clock format line so progressive trimming keeps separators,
     * paired tag enclosures (e.g. "(E)"), and CJK unit suffixes attached coherently
     * without slicing multi-character Chinese words or stripping leading labels down
     * to a digitless literal. Splits pattern runs on letter change (e.g. "yyyyMd").
     */
    fun tokenizeLine(line: String): List<String> {
        if (line.isEmpty()) return emptyList()
        val tokens = ArrayList<String>()
        val pendingSep = StringBuilder()
        var i = 0
        val n = line.length

        while (i < n) {
            val ch = line[i]
            when {
                ch == '\'' -> {
                    val start = i++
                    val unquoted = StringBuilder()
                    while (i < n) {
                        val c = line[i]
                        if (c == '\'') {
                            if (i + 1 < n && line[i + 1] == '\'') {
                                unquoted.append('\'')
                                i += 2
                            } else {
                                i++
                                break
                            }
                        } else {
                            unquoted.append(c)
                            i++
                        }
                    }
                    val rawQuoted = line.substring(start, i)
                    val inner = unquoted.toString()
                    val canAttach = tokens.isNotEmpty() && pendingSep.all { it.isWhitespace() } && inner.isNotEmpty()
                    when {
                        inner.isEmpty() -> pendingSep.append(rawQuoted)
                        canAttach && (inner.any { it in CLOSING_ENCLOSURES } && inner.all { it in CLOSING_ENCLOSURES || it.isWhitespace() }) -> {
                            tokens[tokens.lastIndex] = tokens[tokens.lastIndex] + pendingSep + rawQuoted
                            pendingSep.setLength(0)
                        }
                        canAttach && (inner.any { it in CJK_UNIT_SUFFIXES } && inner.all { it in CJK_UNIT_SUFFIXES || it.isWhitespace() }) -> {
                            tokens[tokens.lastIndex] = tokens[tokens.lastIndex] + pendingSep + rawQuoted
                            pendingSep.setLength(0)
                        }
                        tokens.isEmpty() || inner.all { it in QUOTED_LEADING_SEPS } -> {
                            pendingSep.append(rawQuoted)
                        }
                        else -> {
                            tokens.add(if (pendingSep.isNotEmpty()) pendingSep.toString() + rawQuoted else rawQuoted)
                            pendingSep.setLength(0)
                        }
                    }
                }

                isAsciiPatternLetter(ch) -> {
                    val start = i
                    while (i < n && line[i] == ch) i++
                    val run = line.substring(start, i)
                    tokens.add(if (pendingSep.isNotEmpty()) pendingSep.toString() + run else run)
                    pendingSep.setLength(0)
                }

                tokens.isNotEmpty() && pendingSep.all { it.isWhitespace() } && ch in CLOSING_ENCLOSURES -> {
                    tokens[tokens.lastIndex] = tokens[tokens.lastIndex] + pendingSep + ch
                    pendingSep.setLength(0)
                    i++
                }

                tokens.isNotEmpty() && shouldAttachCjkUnitToPrevious(line, i, ch, pendingSep) -> {
                    tokens[tokens.lastIndex] = tokens[tokens.lastIndex] + pendingSep + ch
                    pendingSep.setLength(0)
                    i++
                }

                else -> {
                    pendingSep.append(ch)
                    i++
                }
            }
        }

        if (pendingSep.isNotEmpty()) {
            val tail = pendingSep.toString()
            if (tokens.isEmpty() || tail.any { !it.isWhitespace() }) {
                tokens.add(tail)
            }
        }
        return tokens
    }

    /**
     * Builds progressive single-line fallback candidates ordered from longest (original)
     * to shortest non-empty format.
     */
    fun buildSingleLineFallbacks(line: String): List<String> {
        if (line.isEmpty()) return emptyList()
        val tokens = tokenizeLine(line)
        if (tokens.size <= 1) return listOf(line)

        val result = ArrayList<String>(tokens.size)
        val sb = StringBuilder(line.length)
        for (count in tokens.size downTo 1) {
            sb.setLength(0)
            for (j in 0 until count) {
                sb.append(tokens[j])
            }
            val candidate = sb.toString()
            if (candidate.isNotEmpty() && (result.isEmpty() || result.last() != candidate)) {
                result.add(candidate)
            }
        }
        return if (result.isEmpty()) listOf(line) else result
    }

    /**
     * Builds per-line fallback chains (splitting on '\n' for double-row clocks so each row
     * trims independently only as much as needed).
     */
    fun buildPerLineFallbacks(format: String): List<List<String>> {
        if (format.isEmpty()) return emptyList()
        return format.split('\n').map { line ->
            if (line.isEmpty()) listOf("") else buildSingleLineFallbacks(line)
        }
    }

    /**
     * Returns true if [format] contains an unquoted 's' pattern character (seconds field).
     */
    fun hasUnquotedSeconds(format: String): Boolean {
        var inQuotes = false
        var i = 0
        val n = format.length
        while (i < n) {
            val c = format[i]
            if (c == '\'') {
                if (i + 1 < n && format[i + 1] == '\'') {
                    i += 2
                    continue
                }
                inQuotes = !inQuotes
            } else if (!inQuotes && c == 's') {
                return true
            }
            i++
        }
        return false
    }

    fun rectsVerticallyOverlap(
        clockTopPx: Int,
        clockBottomPx: Int,
        islandTopPx: Int,
        islandBottomPx: Int
    ): Boolean =
        clockBottomPx > clockTopPx &&
            islandBottomPx > islandTopPx &&
            islandTopPx < clockBottomPx &&
            islandBottomPx > clockTopPx

    /**
     * Computes maximum allowed clock width (px) before the Super Island using Xiaomi's steady-state
     * geometry (`locWithoutTransform - translationX` for LTR, `locWithoutTransform + width - translationX`
     * for RTL, matching `IslandStretchAnimation`'s `-translationX` on `leftContainer`), or null when the
     * island does not horizontally constrain the clock.
     */
    fun computeAvailableWidthPx(
        isRtl: Boolean,
        clockLeftPx: Int,
        clockWidthPx: Int,
        translationX: Float,
        islandLeftPx: Int,
        islandRightPx: Int,
        paddingPx: Int
    ): Int? {
        if (clockWidthPx < 0 || islandRightPx <= islandLeftPx) return null
        val tx = translationX.roundToInt()
        return if (!isRtl) {
            val steadyLeft = clockLeftPx - tx
            if (islandRightPx <= steadyLeft) null
            else max(0, (islandLeftPx - paddingPx) - steadyLeft)
        } else {
            val steadyRight = (clockLeftPx + clockWidthPx) - tx
            if (islandLeftPx >= steadyRight) null
            else max(0, steadyRight - (islandRightPx + paddingPx))
        }
    }

    /**
     * Picks the best fallback level index for a single line given candidate widths (index 0 = full).
     * Downgrades immediately on overflow; upgrades only when at least [hysteresisPx] slack exists.
     */
    fun selectBestLevel(
        candidateWidthsPx: FloatArray,
        currentIdx: Int,
        availableWidthPx: Int?,
        hysteresisPx: Float
    ): Int {
        if (candidateWidthsPx.isEmpty() || availableWidthPx == null) return 0
        val maxIdx = candidateWidthsPx.lastIndex
        val safeCurrent = currentIdx.coerceIn(0, maxIdx)

        if (candidateWidthsPx[safeCurrent] <= availableWidthPx) {
            val recoverLimit = availableWidthPx - hysteresisPx
            for (i in 0 until safeCurrent) {
                if (candidateWidthsPx[i] <= recoverLimit) return i
            }
            return safeCurrent
        }

        for (i in (safeCurrent + 1)..maxIdx) {
            if (candidateWidthsPx[i] <= availableWidthPx) return i
        }
        return maxIdx
    }
}
