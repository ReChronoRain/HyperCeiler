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

import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import java.lang.reflect.Method

internal class MobileTypeViewRenderer(
    private val showMobileType: Boolean,
    private val hideIndicator: Boolean,
    private val mobileNetworkType: Int,
    private val visibilityResolver: MobileTypeVisibilityResolver,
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
        if (showName.isNotEmpty() && previousText != showName) {
            textView.text = showName
        }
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
}
