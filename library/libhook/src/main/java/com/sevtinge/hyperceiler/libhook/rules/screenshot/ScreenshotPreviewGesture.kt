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
package com.sevtinge.hyperceiler.libhook.rules.screenshot

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
import java.lang.ref.WeakReference
import kotlin.math.abs

/**
 * 截屏预览小窗手势化。
 *
 * 把预览小窗上的「分享」「截长屏」两个按钮隐藏，改为在小窗上滑动触发：
 * - 向左滑 -> 分享
 * - 向下滑 -> 截长屏
 * - 其它方向不做处理，保持原生行为（拖到屏幕边缘关闭小窗）
 *
 * 按钮与卡片的 id 取自 `com.miui.screenshot` 的预览浮窗视图树：
 * `global_screenshot`（预览卡片）、`btnShare`、`btnLongShot`、`btnLongShotViewGroup`。
 * 触发动作通过 `callOnClick()` 复用原生点击逻辑，不重写分享/长截屏实现。
 */
object ScreenshotPreviewGesture : BaseHook() {

    private const val ID_CARD = "global_screenshot"
    private const val ID_SHARE = "btnShare"
    private const val ID_LONG_SHOT = "btnLongShot"
    private const val ID_LONG_SHOT_GROUP = "btnLongShotViewGroup"

    private const val WINDOW_TYPE_MIN = 2000
    private const val WINDOW_TYPE_MAX = 2999
    private const val SWIPE_THRESHOLD_DP = 40f
    private const val SWIPE_RATIO = 1.4f
    private const val MAX_PARENT_DEPTH = 8

    private const val GESTURE_NONE = 0
    private const val GESTURE_SHARE = 1
    private const val GESTURE_LONG_SHOT = 2

    private var shareRef: WeakReference<View>? = null
    private var longShotRef: WeakReference<View>? = null
    private var longShotGroupRef: WeakReference<View>? = null
    private var touchTargetRef: WeakReference<View>? = null

    private var downX = 0f
    private var downY = 0f
    private var gesture = GESTURE_NONE

    override fun init() {
        hookAddView()
        hookSetView()
        hookTouch()
    }

    /** 预览窗通过 WindowManager 添加时，等布局完成再看视图树 */
    private fun hookAddView() {
        hookAllMethods("android.view.WindowManagerGlobal", "addView", object : IMethodHook {
            override fun before(param: HookParam) {
                val root = param.args.getOrNull(0) as? View ?: return
                val lp = param.args.getOrNull(1) as? WindowManager.LayoutParams ?: return
                if (!isOverlayWindow(lp)) return
                root.post { bind(root) }
            }
        })
    }

    /** 兜底路径：部分版本上 addView 不在被 hook 的链路上，这里再抓一次 */
    private fun hookSetView() {
        hookAllMethods("android.view.ViewRootImpl", "setView", object : IMethodHook {
            override fun before(param: HookParam) {
                val root = param.args.getOrNull(0) as? View ?: return
                val lp = param.args.getOrNull(1) as? WindowManager.LayoutParams ?: return
                if (!isOverlayWindow(lp)) return
                root.post { bind(root) }
            }
        })
    }

    /**
     * 手势：只处理落在预览卡片上的触摸。
     * 卡片用 id 名反查（视图类名会被混淆，id 名在各版本间稳定）。
     */
    private fun hookTouch() {
        hookAllMethods("android.view.View", "dispatchTouchEvent", object : IMethodHook {
            override fun before(param: HookParam) {
                val view = param.thisObject as? View ?: return
                val event = param.args.getOrNull(0) as? MotionEvent ?: return
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    if (!isInsideCard(view)) return
                    touchTargetRef = WeakReference(view)
                    downX = event.rawX
                    downY = event.rawY
                    gesture = GESTURE_NONE
                    ensureButtonsHidden()
                    return
                }
                if (view !== touchTargetRef?.get()) return
                if (handleMove(view, event)) param.result = true
            }
        })
    }

    private fun handleMove(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (gesture != GESTURE_NONE) return true
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                val threshold = SWIPE_THRESHOLD_DP * view.resources.displayMetrics.density
                if (dx <= -threshold && abs(dx) > abs(dy) * SWIPE_RATIO) {
                    gesture = GESTURE_SHARE
                    return true
                }
                if (dy >= threshold && abs(dy) > abs(dx) * SWIPE_RATIO) {
                    gesture = GESTURE_LONG_SHOT
                    return true
                }
            }

            MotionEvent.ACTION_UP -> {
                val current = gesture
                gesture = GESTURE_NONE
                if (current == GESTURE_NONE) return false
                if (current == GESTURE_SHARE) click(shareRef, "share")
                else click(longShotRef, "longShot")
                return true
            }

            MotionEvent.ACTION_CANCEL -> gesture = GESTURE_NONE
        }
        return false
    }

    /** 从被触摸的 View 往上找，看是不是落在预览卡片里 */
    private fun isInsideCard(view: View): Boolean {
        var current: View? = view
        var depth = 0
        while (current != null && depth <= MAX_PARENT_DEPTH) {
            if (resourceName(current) == ID_CARD) return true
            current = current.parent as? View
            depth++
        }
        return false
    }

    private fun bind(root: View) {
        val views = HashMap<String, View>()
        collect(root, views)
        views[ID_SHARE]?.let {
            shareRef = WeakReference(it)
            hide(it)
        }
        views[ID_LONG_SHOT]?.let { longShotRef = WeakReference(it) }
        views[ID_LONG_SHOT_GROUP]?.let {
            longShotGroupRef = WeakReference(it)
            hide(it)
        }
        if (shareRef != null || longShotRef != null) {
            XposedLog.d(TAG, packageName, "preview actions hidden: share=${shareRef != null} longShot=${longShotRef != null}")
        }
    }

    private fun collect(view: View, out: MutableMap<String, View>) {
        resourceName(view)?.let { out[it] = view }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) collect(view.getChildAt(index), out)
        }
    }

    private fun ensureButtonsHidden() {
        shareRef?.get()?.let { hide(it) }
        longShotGroupRef?.get()?.let { hide(it) }
    }

    private fun hide(view: View) {
        if (view.visibility != View.GONE) view.visibility = View.GONE
    }

    private fun click(ref: WeakReference<View>?, action: String) {
        val view = ref?.get()
        if (view == null) {
            XposedLog.w(TAG, packageName, "preview action view lost: $action")
            return
        }
        runCatching { view.callOnClick() }
            .onSuccess { XposedLog.d(TAG, packageName, "preview gesture triggered: $action") }
            .onFailure { XposedLog.w(TAG, packageName, "preview gesture failed: $action", it) }
    }

    private fun resourceName(view: View): String? {
        val id = view.id
        if (id == View.NO_ID) return null
        return runCatching { view.resources.getResourceEntryName(id) }.getOrNull()
    }

    private fun isOverlayWindow(lp: WindowManager.LayoutParams): Boolean {
        return lp.type in WINDOW_TYPE_MIN..WINDOW_TYPE_MAX
    }
}
