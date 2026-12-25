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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.island

import android.content.Context
import android.util.TypedValue
import android.widget.FrameLayout
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.appbase.systemui.MusicBaseHook
import io.github.lingqiqi5211.ezhooktool.core.callMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.interceptHookMethod
import java.util.WeakHashMap

/**
 * Super Island big-island layout hooks for focus lyric gap/margin and Pad max width.
 */
object IslandLyricLayout {
    private const val TAG = "IslandLyricLayout"

    const val PREF_REMOVE_CUTOUT_GAP = "system_ui_statusbar_music_remove_cutout_gap"
    const val PREF_MARGIN_HORIZONTAL_SWITCH = "system_ui_statusbar_music_margin_horizontal_switch"
    const val PREF_MARGIN_HORIZONTAL = "system_ui_statusbar_music_margin_horizontal"
    const val PREF_PAD_MAX_WIDTH_SWITCH = "system_ui_island_pad_max_width_switch"
    const val PREF_PAD_MAX_WIDTH = "system_ui_island_pad_max_width"

    private const val DEFAULT_MARGIN_DP = 8
    private const val DEFAULT_PAD_MAX_WIDTH_DP = 320
    private const val MIN_PAD_MAX_WIDTH_DP = 180

    private const val CLASS_PAD_HELPER =
        "miui.systemui.dynamicisland.window.content.helpers.DynamicIslandContentViewPadHelper"
    private const val CLASS_BASE_CONTENT_VIEW =
        "miui.systemui.dynamicisland.window.content.DynamicIslandBaseContentView"
    private const val CLASS_CONTENT_VIEW =
        "miui.systemui.dynamicisland.window.content.DynamicIslandContentView"
    private const val CLASS_CONTENT_FAKE_VIEW =
        "miui.systemui.dynamicisland.window.content.DynamicIslandContentFakeView"
    private const val CLASS_TEMPLATE_FACTORY =
        "miui.systemui.dynamicisland.template.IslandTemplateFactory"

    private const val METHOD_UPDATE_LAYOUT = "updateBigIslandLayout"
    private const val METHOD_CALC_WIDTH = "calculateBigIslandWidth"
    private const val METHOD_UPDATE_CUTOUT = "updateCutoutWidth"

    private val lyricKeyToken = "|com.android.systemui|${MusicBaseHook.CHANNEL_ID.hashCode()}|"
    private val inFocusLyricScope = ThreadLocal<Boolean>()

    /** Returns whether any Super Island lyric layout or tablet max-width preference is enabled. */
    fun isAnyEnabled(): Boolean {
        val removeGap = PrefsBridge.getBoolean(PREF_REMOVE_CUTOUT_GAP)
        val customMargin = PrefsBridge.getBoolean(PREF_MARGIN_HORIZONTAL_SWITCH)
        val customPadWidth = PrefsBridge.getBoolean(PREF_PAD_MAX_WIDTH_SWITCH)
        return removeGap || customMargin || customPadWidth
    }

    /** Installs Dynamic Island layout hooks into the plugin [classLoader] when any option is enabled. */
    fun initLoader(classLoader: ClassLoader) {
        if (!isAnyEnabled()) return
        hookPadHelpers(classLoader)
        hookCutoutWidth(classLoader)
        hookContentViewLayout(classLoader)
    }

    private fun hookPadHelpers(classLoader: ClassLoader) {
        val helperClass = loadClassOrNull(CLASS_PAD_HELPER, classLoader) ?: return
        if (PrefsBridge.getBoolean(PREF_PAD_MAX_WIDTH_SWITCH)) {
            runCatching {
                helperClass.findMethodOrNull { name("getBigIslandMaxWidth") }
                    ?.createAfterHook { param ->
                        resolveMaxWidthPx(param.thisObject)?.let { param.result = it }
                    }
            }.onFailure {
                XposedLog.e(TAG, "getBigIslandMaxWidth hook failed: ${it.message}")
            }
        }
        if (PrefsBridge.getBoolean(PREF_REMOVE_CUTOUT_GAP)) {
            runCatching {
                helperClass.findMethodOrNull { name("getBigIslandFixedMarginWidth") }
                    ?.createAfterHook { param ->
                        if (inFocusLyricScope.get() == true) {
                            param.result = 0
                        }
                    }
            }.onFailure {
                XposedLog.e(TAG, "getBigIslandFixedMarginWidth hook failed: ${it.message}")
            }
        }
    }

    private fun hookCutoutWidth(classLoader: ClassLoader) {
        if (!PrefsBridge.getBoolean(PREF_REMOVE_CUTOUT_GAP)) return
        runCatching {
            loadClassOrNull(CLASS_BASE_CONTENT_VIEW, classLoader)
                ?.findMethodOrNull { name("getFixedCutoutWidth") }
                ?.createAfterHook { param ->
                    if (isFocusLyricContentView(param.thisObject)) {
                        param.result = 0
                    }
                }
        }.onFailure {
            XposedLog.e(TAG, "getFixedCutoutWidth hook failed: ${it.message}")
        }
        runCatching {
            loadClassOrNull(CLASS_TEMPLATE_FACTORY, classLoader)
                ?.findMethodOrNull { name(METHOD_UPDATE_CUTOUT) }
                ?.createBeforeHook { param ->
                    val data = param.args.getOrNull(0)
                    val key = data?.callMethodOrNull("getKey") as? String
                    if (isFocusLyricKey(key) && param.args.size > 1) {
                        param.args[1] = 0
                    }
                }
        }.onFailure {
            XposedLog.e(TAG, "updateCutoutWidth hook failed: ${it.message}")
        }
    }

    private fun hookContentViewLayout(classLoader: ClassLoader) {
        val adjustLayout = PrefsBridge.getBoolean(PREF_REMOVE_CUTOUT_GAP) ||
            PrefsBridge.getBoolean(PREF_MARGIN_HORIZONTAL_SWITCH)
        if (!adjustLayout) return

        val contentViewClass = loadClassOrNull(CLASS_CONTENT_VIEW, classLoader)
        if (contentViewClass?.findMethodOrNull { name(METHOD_CALC_WIDTH) } != null) {
            runCatching {
                contentViewClass.interceptHookMethod(METHOD_CALC_WIDTH) { chain ->
                    val isLyric = isFocusLyricContentView(chain.thisObject)
                    AreaPaddingApplier.applyForContentView(chain.thisObject, isLyric, isFake = false)
                    val prev = inFocusLyricScope.get()
                    inFocusLyricScope.set(isLyric)
                    try {
                        chain.proceed()
                    } finally {
                        if (prev == null) {
                            inFocusLyricScope.remove()
                        } else {
                            inFocusLyricScope.set(prev)
                        }
                    }
                }
            }.onFailure {
                XposedLog.e(TAG, "calculateBigIslandWidth hook failed: ${it.message}")
            }
        }

        runCatching {
            contentViewClass?.findMethodOrNull { name(METHOD_UPDATE_LAYOUT) }
                ?.createAfterHook { param ->
                    val isLyric = isFocusLyricContentView(param.thisObject)
                    AreaPaddingApplier.applyForContentView(param.thisObject, isLyric, isFake = false)
                }
        }.onFailure {
            XposedLog.e(TAG, "updateBigIslandLayout hook failed: ${it.message}")
        }

        runCatching {
            loadClassOrNull(CLASS_CONTENT_FAKE_VIEW, classLoader)
                ?.findMethodOrNull { name(METHOD_UPDATE_LAYOUT) }
                ?.createAfterHook { param ->
                    val realView = param.thisObject?.callMethodOrNull("getRealView")
                    val isLyric = isFocusLyricContentView(realView)
                    AreaPaddingApplier.applyForContentView(param.thisObject, isLyric, isFake = true)
                }
        }.onFailure {
            XposedLog.e(TAG, "fake updateBigIslandLayout hook failed: ${it.message}")
        }
    }

    internal fun isFocusLyricContentView(view: Any?): Boolean {
        val data = view?.callMethodOrNull("getCurrentIslandData")
        val key = data?.callMethodOrNull("getKey") as? String
        return isFocusLyricKey(key)
    }

    internal fun isFocusLyricKey(key: String?): Boolean {
        return key != null && key.contains(lyricKeyToken)
    }

    private fun resolveMaxWidthPx(helper: Any?): Int? {
        val ctx = helper?.getObjectFieldOrNullAs<Context>("context") ?: return null
        val configuredDp = PrefsBridge.getInt(PREF_PAD_MAX_WIDTH, DEFAULT_PAD_MAX_WIDTH_DP)
        val clampedDp = configuredDp.coerceAtLeast(MIN_PAD_MAX_WIDTH_DP)
        val rawPx = dpToPx(ctx, clampedDp)
        val screenWidth = ctx.resources.displayMetrics.widthPixels
        return if (screenWidth > 0) rawPx.coerceAtMost(screenWidth) else rawPx
    }

    internal fun dpToPx(context: Context, dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }

    internal fun customOuterMarginDp(): Int {
        return PrefsBridge.getInt(PREF_MARGIN_HORIZONTAL, DEFAULT_MARGIN_DP).coerceAtLeast(0)
    }
}

/**
 * Applies and restores start/end paddings on big-island left and right containers.
 */
private object AreaPaddingApplier {
    private val originalPaddings = WeakHashMap<FrameLayout, IntArray>()

    fun applyForContentView(contentView: Any?, isLyric: Boolean, isFake: Boolean) {
        if (contentView == null) return
        val leftMethod = if (isFake) "getFakeFirstLayout" else "getBigIslandAreaLeft"
        val rightMethod = if (isFake) "getFakeSecondLayout" else "getBigIslandAreaRight"
        val left = contentView.callMethodOrNull(leftMethod) as? FrameLayout
        val right = contentView.callMethodOrNull(rightMethod) as? FrameLayout
        applySingle(left, isLeft = true, isLyric = isLyric)
        applySingle(right, isLeft = false, isLyric = isLyric)
    }

    private fun applySingle(view: FrameLayout?, isLeft: Boolean, isLyric: Boolean) {
        if (view == null) return
        val base = synchronized(originalPaddings) {
            originalPaddings.getOrPut(view) {
                intArrayOf(view.paddingStart, view.paddingTop, view.paddingEnd, view.paddingBottom)
            }
        }
        if (!isLyric) {
            restore(view, base)
            return
        }
        val removeGap = PrefsBridge.getBoolean(IslandLyricLayout.PREF_REMOVE_CUTOUT_GAP)
        val customMargin = PrefsBridge.getBoolean(IslandLyricLayout.PREF_MARGIN_HORIZONTAL_SWITCH)
        val defaultOuter = if (isLeft) base[0] else base[2]
        val defaultInner = if (isLeft) base[2] else base[0]
        val outerPx = if (customMargin) {
            IslandLyricLayout.dpToPx(view.context, IslandLyricLayout.customOuterMarginDp())
        } else {
            defaultOuter
        }
        val innerPx = if (removeGap) 0 else defaultInner
        val targetStart = if (isLeft) outerPx else innerPx
        val targetEnd = if (isLeft) innerPx else outerPx
        val changed = view.paddingStart != targetStart || view.paddingEnd != targetEnd
        if (changed) {
            view.setPaddingRelative(targetStart, base[1], targetEnd, base[3])
        }
    }

    private fun restore(view: FrameLayout, base: IntArray) {
        val changed = view.paddingStart != base[0] || view.paddingEnd != base[2]
        if (changed) {
            view.setPaddingRelative(base[0], base[1], base[2], base[3])
        }
    }
}
