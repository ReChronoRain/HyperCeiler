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

package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.mobile.support

import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px
import java.lang.reflect.Method

internal class MobileTypeViewRenderer(
    private val showMobileType: Boolean,
    private val hideIndicator: Boolean,
    private val mobileNetworkType: Int,
    private val visibilityResolver: MobileTypeVisibilityResolver,
    private val subscriptSizeRatio: Float,
    private val subscriptDropDp: Float,
    private val baseRightMarginDp: Float,
    private val gaRightMarginOffsetDp: Float,
    private val updateMobileTypeDrawable: (imageView: ImageView, showName: String) -> Unit,
) {
    @Volatile private var displayableCheckedClass: Class<*>? = null
    @Volatile private var setIconVisibleMethod: Method? = null
    @Volatile private var getIslandStateMethod: Method? = null

    private fun resolveDisplayableMethods(cls: Class<*>) {
        if (displayableCheckedClass === cls) return
        setIconVisibleMethod = runCatching {
            cls.getMethod("setIconVisible", Boolean::class.javaPrimitiveType)
        }.getOrNull()
        getIslandStateMethod = runCatching {
            cls.getMethod("getIslandState")
        }.getOrNull()
        displayableCheckedClass = cls
    }

    fun applyLargeMobileType(textView: TextView?, showName: String, largeTypeVisible: Boolean) {
        if (textView == null) return

        val previousText = textView.text?.toString().orEmpty()
        val displayName = showName.ifEmpty { previousText }
        if (showName.isNotEmpty()) {
            val isGa = showName.length >= 2 && showName.endsWith("GA", ignoreCase = true)
            if (isGa) {
                val shiftPx = dp2px(subscriptDropDp)
                if (previousText != showName || !isDecorationUpToDate(textView.text, shiftPx)) {
                    textView.text = decorateMobileTypeText(showName, shiftPx)
                }
            } else if (previousText != showName) {
                textView.text = showName
            }
        }
        applyRightMargin(textView, displayName)
        if (showMobileType) {
            val shouldShow = largeTypeVisible && displayName.isNotEmpty()
            resolveDisplayableMethods(textView.javaClass)
            runCatching { setIconVisibleMethod?.invoke(textView, shouldShow) }
            val hiddenByIsland = runCatching {
                (getIslandStateMethod?.invoke(textView) as? Int) == 10
            }.getOrDefault(false)
            if (!hiddenByIsland) {
                textView.isVisible = shouldShow
                if (shouldShow && textView.alpha < 0.99f) {
                    textView.alpha = 1f
                }
            }
        }
    }

    fun applyInOut(indicatorView: ImageView?, inOutVisible: Boolean?) {
        if (indicatorView == null || hideIndicator) return
        if (inOutVisible != null) {
            indicatorView.isVisible = inOutVisible
        }
    }

    fun applySmallMobileType(imageView: ImageView?, smallVisible: Boolean, showName: String) {
        if (showMobileType || imageView == null) return

        imageView.isVisible = smallVisible

        val shouldRefreshDrawable = if (mobileNetworkType == 4 && !visibilityResolver.shouldUseDualRowDataSimSync()) {
            showName.isNotEmpty()
        } else {
            visibilityResolver.shouldRefreshSmallMobileTypeDrawable(smallVisible, showName)
        }
        if (shouldRefreshDrawable) {
            updateMobileTypeDrawable(imageView, showName)
        }
    }

    private fun applyRightMargin(textView: TextView, showName: String) {
        val isGa = showName.endsWith("GA", ignoreCase = true)
        val marginDp = baseRightMarginDp + if (isGa) gaRightMarginOffsetDp else 0f
        val rightPx = dp2px(marginDp.coerceAtLeast(0f))
        if (textView.paddingRight != rightPx) {
            textView.setPadding(
                textView.paddingLeft,
                textView.paddingTop,
                rightPx,
                textView.paddingBottom
            )
        }
    }

    private fun isDecorationUpToDate(current: CharSequence?, expectedShiftPx: Int): Boolean {
        if (current !is Spanned) return false
        val shift = current.getSpans(0, current.length, SubscriptBaselineSpan::class.java)
            .firstOrNull() ?: return false
        if (shift.shiftPx != expectedShiftPx) return false
        val sizeSpan = current.getSpans(0, current.length, RelativeSizeSpan::class.java)
            .firstOrNull() ?: return false
        return sizeSpan.sizeChange == subscriptSizeRatio
    }

    private fun decorateMobileTypeText(text: String, shiftPx: Int): CharSequence {
        val aStart = text.length - 1
        return SpannableString(text).apply {
            setSpan(
                RelativeSizeSpan(subscriptSizeRatio),
                aStart,
                text.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            setSpan(
                SubscriptBaselineSpan(shiftPx),
                aStart,
                text.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }
}
