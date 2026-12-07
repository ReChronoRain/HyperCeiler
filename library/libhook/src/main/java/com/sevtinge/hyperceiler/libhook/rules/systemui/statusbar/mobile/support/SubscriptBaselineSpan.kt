/*
 * This file is part of HyperCeiler.

 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.

 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.

 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.

 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */

package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.mobile.support

import android.text.TextPaint
import android.text.style.MetricAffectingSpan

/**
 * 仅下沉文字基线，将 "5GA" 末尾的 A 调整为右下角小标，字号由 RelativeSizeSpan 独立控制。
 *
 * @param shiftPx 下沉的像素数，正值向下
 */
internal class SubscriptBaselineSpan(val shiftPx: Int) : MetricAffectingSpan() {

    override fun updateDrawState(tp: TextPaint) {
        tp.baselineShift += shiftPx
    }

    override fun updateMeasureState(tp: TextPaint) {
        tp.baselineShift += shiftPx
    }
}
