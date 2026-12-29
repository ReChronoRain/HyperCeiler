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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.Layout
import android.text.TextUtils
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import kotlin.math.ceil
import kotlin.math.min
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import java.util.IdentityHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 状态栏指示器统一刷新基准、同帧 Choreographer 主时钟与亮/息屏状态协调器。
 *
 * 时钟指示器、网速指示器与硬件指示器统一共享同一个主线程 Choreographer VSYNC 节拍，
 * 以墙上时钟 (System.currentTimeMillis) 整周期边界为相位基准，并在同一 doFrame 帧内同步提交 UI 更新；
 * 息屏时统一暂停采样与刷新，亮屏时立即触发刷新并恢复同步。
 */
object StatusBarRefreshClock {
    private const val DEFAULT_MIN_LEAD_MS = 50L
    const val DEFAULT_PRE_SAMPLE_LEAD_MS = 35L

    interface ScreenStateListener {
        fun onScreenOn()
        fun onScreenOff()
    }

    interface FrameTickListener {
        /** 期望刷新周期（毫秒），必须 > 0；返回 <= 0 时跳过本次调度 */
        fun getIntervalMs(): Long

        /** 在主线程 Choreographer.doFrame 内同步触发（同帧提交 UI） */
        fun onFrameTick(nowMs: Long, alignedBoundaryMs: Long)
    }

    private val screenListeners = CopyOnWriteArrayList<ScreenStateListener>()
    private val tickListeners = CopyOnWriteArrayList<FrameTickListener>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val nextDueMap = IdentityHashMap<FrameTickListener, Long>()
    private val activeSet = IdentityHashMap<FrameTickListener, Boolean>()
    private val visibilitySyncCallbacks = CopyOnWriteArrayList<Runnable>()
    @Volatile
    private var controlCenterFullyExpanded: Boolean = false
    @Volatile
    private var controlCenterHeaderViewRef: WeakReference<View>? = null

    private var choreographer: Choreographer? = null
    private var frameScheduled = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var screenReceiver: BroadcastReceiver? = null

    @Volatile
    private var screenInteractive: Boolean = true

    private val masterFrameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            frameScheduled = false
            if (tickListeners.isEmpty() || !isScreenInteractive()) {
                nextDueMap.clear()
                return
            }

            val nowMs = System.currentTimeMillis()
            var minDue = Long.MAX_VALUE
            activeSet.clear()

            for (listener in tickListeners) {
                val interval = runCatching { listener.getIntervalMs() }.getOrDefault(0L)
                if (interval <= 0L) continue
                activeSet[listener] = java.lang.Boolean.TRUE

                var due = nextDueMap[listener]
                if (due == null || nowMs >= due) {
                    runCatching { listener.onFrameTick(nowMs, due ?: nowMs) }
                    due = computeNextBoundaryMs(nowMs, interval)
                    nextDueMap[listener] = due
                }
                if (due < minDue) {
                    minDue = due
                }
            }

            val iter = nextDueMap.keys.iterator()
            while (iter.hasNext()) {
                if (!activeSet.containsKey(iter.next())) {
                    iter.remove()
                }
            }
            activeSet.clear()

            scheduleNextAtOnMainThread(minDue, nowMs)
        }
    }

    private fun computeNextBoundaryMs(nowMs: Long, intervalMs: Long): Long {
        val rem = Math.floorMod(nowMs, intervalMs)
        return nowMs + (intervalMs - rem)
    }

    private fun runOnMainThread(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun scheduleNextAtOnMainThread(minDue: Long, nowMs: Long) {
        if (minDue == Long.MAX_VALUE || tickListeners.isEmpty() || !isScreenInteractive()) {
            return
        }
        val target = choreographer ?: Choreographer.getInstance().also { choreographer = it }
        val delay = (minDue - nowMs).coerceAtLeast(1L)
        if (frameScheduled) {
            target.removeFrameCallback(masterFrameCallback)
        }
        frameScheduled = true
        target.postFrameCallbackDelayed(masterFrameCallback, delay)
    }

    private fun pauseMasterTickerOnMainThread() {
        frameScheduled = false
        choreographer?.removeFrameCallback(masterFrameCallback)
        nextDueMap.clear()
    }

    /**
     * 计算距离下一个与墙上时钟对齐的刷新时刻的延迟（毫秒）。
     */
    @JvmStatic
    @JvmOverloads
    fun nextAlignedDelayMs(intervalMs: Long, minLeadMs: Long = DEFAULT_MIN_LEAD_MS): Long {
        if (intervalMs <= 0L) return 0L
        val now = System.currentTimeMillis()
        val rem = Math.floorMod(now, intervalMs)
        var delay = intervalMs - rem
        if (delay <= 0L) {
            delay = intervalMs
        } else if (minLeadMs > 0L && delay < minLeadMs && intervalMs > minLeadMs) {
            delay += intervalMs
        }
        return delay
    }

    /**
     * 计算距离下一次后台预采样时刻（对齐边界前 leadMs 毫秒）的延迟。
     * 用于让后台线程在整秒前完成采样，随后在整秒 VSYNC 帧与时钟同帧提交 UI。
     */
    @JvmStatic
    @JvmOverloads
    fun nextPreSampleDelayMs(intervalMs: Long, leadMs: Long = DEFAULT_PRE_SAMPLE_LEAD_MS): Long {
        if (intervalMs <= 0L) return 0L
        val effectiveLead = leadMs.coerceIn(0L, intervalMs / 4L)
        val now = System.currentTimeMillis()
        val rem = Math.floorMod(now, intervalMs)
        var target = now + (intervalMs - rem) - effectiveLead
        if (target - now < DEFAULT_MIN_LEAD_MS) {
            target += intervalMs
        }
        return (target - now).coerceAtLeast(1L)
    }

    /**
     * 距离下一个整周期边界还剩多少毫秒（范围 1..intervalMs）。
     */
    @JvmStatic
    fun msUntilNextBoundary(intervalMs: Long): Long {
        if (intervalMs <= 0L) return 0L
        val now = System.currentTimeMillis()
        val rem = Math.floorMod(now, intervalMs)
        return intervalMs - rem
    }

    /**
     * 亮/息屏状态查询。
     * 注册屏幕状态广播后直接读取内存态布尔值，避免在主线程 Choreographer.doFrame 内反复发起 PowerManager Binder IPC。
     */
    @JvmStatic
    @JvmOverloads
    fun isScreenInteractive(context: Context? = null): Boolean {
        val ctx = context?.applicationContext ?: context ?: appContext
        if (screenReceiver == null && ctx != null) {
            ensureScreenReceiver(ctx)
        }
        if (screenReceiver != null) {
            return screenInteractive
        }
        val pm = ctx?.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm != null) {
            val interactive = pm.isInteractive
            screenInteractive = interactive
            return interactive
        }
        return screenInteractive
    }

    /**
     * 在完全不修改 View 持久化 LayoutParams（不改变用户宽度、绝不产生省略号）的前提下更新文本：
     * - 当新文本精确测量宽度（Layout.getDesiredWidth）不超过当前已布局宽度且行数一致、收缩不超过 1.5dp 时，
     *   仅在 setText() 调用瞬间让 TextView.checkForRelayout() 命中快速路径（仅局部 invalidate，零整窗 requestLayout），
     *   随后立即在 finally 中恢复原 lp.width（如 WRAP_CONTENT）；
     * - 一旦新文本哪怕宽出 1px、换行变化或明显变窄，均走完整原生 WRAP_CONTENT 测量与重排，正常顶开/回缩相邻图标。
     */
    @JvmStatic
    fun setTextPreservingLayout(tv: TextView, newText: CharSequence) {
        if (TextUtils.equals(tv.text, newText)) return

        val lp = tv.layoutParams
        val existingLayout = tv.layout
        if (lp == null || existingLayout == null || !tv.isLaidOut || tv.width <= 0 || newText.isEmpty()) {
            tv.text = newText
            return
        }

        // 若原本就是固定宽度（非 WRAP_CONTENT），原生 checkForRelayout 已自动走快速路径
        if (lp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
            tv.text = newText
            return
        }

        val availW = tv.width - tv.compoundPaddingLeft - tv.compoundPaddingRight
        val maxFitW = min(existingLayout.width, availW)
        if (maxFitW <= 0) {
            tv.text = newText
            return
        }

        val lineCount = existingLayout.lineCount
        for (i in 0 until lineCount) {
            if (existingLayout.getEllipsisCount(i) > 0) {
                tv.text = newText
                return
            }
        }

        val oldText = tv.text ?: ""
        val expectedLines = countLines(newText)
        if (countLines(oldText) != expectedLines) {
            tv.text = newText
            return
        }

        val desiredW = ceil(Layout.getDesiredWidth(newText, tv.paint).toDouble()).toInt()
        val tolPx = ceil((1.5f * tv.resources.displayMetrics.density).toDouble()).toInt().coerceAtLeast(3)
        if (desiredW <= 0 || desiredW > maxFitW || (maxFitW - desiredW) > tolPx) {
            // 需要变宽或明显变窄：优先在固定尺寸头部容器内做局部重排，不向上冒泡触发整窗（如控制中心）重排
            if (!setTextWithLocalizedRelayout(tv, newText)) {
                tv.text = newText
            }
            return
        }

        val savedW = lp.width
        lp.width = tv.width
        try {
            tv.text = newText
        } finally {
            lp.width = savedW
        }

        // 同步兜底校验：若回退字体/boundsForWidth 导致实际 Layout 发生任何意外折行或省略号，
        // 立刻在 WRAP_CONTENT 下重新排版（优先局部重排），确保绝不出现 "..."。
        val afterLayout = tv.layout
        if (afterLayout != null) {
            var needsRelayout = afterLayout.lineCount > expectedLines
            if (!needsRelayout) {
                for (i in 0 until afterLayout.lineCount) {
                    if (afterLayout.getEllipsisCount(i) > 0) {
                        needsRelayout = true
                        break
                    }
                }
            }
            if (needsRelayout) {
                if (!setTextWithLocalizedRelayout(tv, newText)) {
                    tv.text = newText
                }
            }
        }
    }

    /**
     * 检查目标指示器的父级链是否处于可见且非完全透明状态。
     */
    @JvmStatic
    fun isParentAlphaVisible(view: View): Boolean {
        if (!view.isAttachedToWindow) return false
        var cur = view.parent as? View
        while (cur != null) {
            if (cur.visibility != View.VISIBLE || cur.alpha <= 0.001f) return false
            cur = cur.parent as? View
        }
        return true
    }

    /**
     * 由控制中心展开进度回调精确同步：仅当控制中心完全展开（progress >= 0.999f，顶部小时钟彻底不可见）时为 true；
     * 下拉/上滑过渡动画期间保持 false，确保小时钟全程实时走秒。
     */
    @JvmStatic
    @JvmOverloads
    fun setControlCenterFullyExpanded(expanded: Boolean, headerView: View? = null): Boolean {
        if (headerView != null) {
            controlCenterHeaderViewRef = WeakReference(headerView)
        }
        val prev = controlCenterFullyExpanded
        controlCenterFullyExpanded = expanded
        return prev != expanded
    }

    @JvmStatic
    fun isControlCenterCoveringStatusBar(): Boolean {
        if (!controlCenterFullyExpanded) return false
        val hv = controlCenterHeaderViewRef?.get()
        if (hv != null && (!hv.isAttachedToWindow || !hv.isShown)) {
            controlCenterFullyExpanded = false
            return false
        }
        return true
    }

    @JvmStatic
    fun registerVisibilitySyncCallback(callback: Runnable) {
        visibilitySyncCallbacks.addIfAbsent(callback)
    }

    @JvmStatic
    fun unregisterVisibilitySyncCallback(callback: Runnable) {
        visibilitySyncCallbacks.remove(callback)
    }

    @JvmStatic
    fun notifyStatusBarVisibilityChanged() {
        for (cb in visibilitySyncCallbacks) {
            runCatching { cb.run() }
        }
    }

    private val viewPrivateFlagsField: Field? by lazy {
        runCatching {
            View::class.java.getDeclaredField("mPrivateFlags").apply { isAccessible = true }
        }.getOrNull()
    }

    private val pflagForceLayout: Int by lazy {
        runCatching {
            View::class.java.getDeclaredField("PFLAG_FORCE_LAYOUT").apply { isAccessible = true }.getInt(null)
        }.getOrDefault(0x00001000)
    }

    private fun findFixedSizeRelayoutBoundary(tv: View): ViewGroup? {
        var cur: ViewParent? = tv.parent
        var depth = 0
        val maxHeaderH = (260f * tv.resources.displayMetrics.density).toInt()
        while (cur is ViewGroup && depth < 8) {
            val parentVg = cur.parent as? ViewGroup ?: return null
            val simpleName = cur.javaClass.simpleName
            // MiuiStatusIconContainer 与 MiuiStatusBatteryContainer 在 XML 中虽为 MATCH_PARENT，
            // 但实际由自定义 onMeasure 按子图标总宽动态收缩/扩张；若在此处截断，图标变宽时会被锁死旧宽度
            // 触发 MiuiStatusIconContainer.hideBySpace 导致最左侧硬件指示器消失。必须向上越过它们，
            // 命中真正固定宽度的外层头部容器（如 status_bar_area / status_icons_container）。
            val isDynamicIconContainer =
                simpleName == "MiuiStatusIconContainer" ||
                simpleName == "MiuiStatusBatteryContainer" ||
                simpleName == "NetworkSpeedView"
            if (!isDynamicIconContainer) {
                val lp = cur.layoutParams
                val parentLp = parentVg.layoutParams
                val parentWrapsWidth = parentLp != null && parentLp.width == ViewGroup.LayoutParams.WRAP_CONTENT
                val parentWrapsHeight = parentLp != null && parentLp.height == ViewGroup.LayoutParams.WRAP_CONTENT
                val wFixed = lp != null && !parentWrapsWidth && (
                    lp.width == ViewGroup.LayoutParams.MATCH_PARENT ||
                    lp.width > 0 ||
                    (lp is LinearLayout.LayoutParams && lp.width == 0 && lp.weight > 0f)
                )
                val hFixed = lp != null && !parentWrapsHeight && (
                    lp.height == ViewGroup.LayoutParams.MATCH_PARENT ||
                    lp.height > 0 ||
                    (lp is LinearLayout.LayoutParams && lp.height == 0 && lp.weight > 0f)
                )
                if (wFixed && hFixed && cur.isLaidOut && cur.width > 0 && cur.height > 0 &&
                    !cur.isLayoutRequested && cur.height <= maxHeaderH
                ) {
                    return cur
                }
            }
            cur = parentVg
            depth++
        }
        return null
    }

    private fun setTextWithLocalizedRelayout(tv: TextView, newText: CharSequence): Boolean {
        val flagsField = viewPrivateFlagsField ?: return false
        val boundary = findFixedSizeRelayoutBoundary(tv) ?: return false
        val forceBit = pflagForceLayout
        val savedFlags = try {
            flagsField.getInt(boundary)
        } catch (_: Throwable) {
            return false
        }
        if ((savedFlags and forceBit) != 0) return false

        var succeeded = false
        try {
            flagsField.setInt(boundary, savedFlags or forceBit)
            tv.text = newText
            if (tv.isLayoutRequested) {
                boundary.measure(
                    View.MeasureSpec.makeMeasureSpec(boundary.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(boundary.height, View.MeasureSpec.EXACTLY)
                )
                boundary.layout(boundary.left, boundary.top, boundary.right, boundary.bottom)
                boundary.invalidate()
            }
            succeeded = true
            return true
        } catch (_: Throwable) {
            return false
        } finally {
            runCatching {
                val curFlags = flagsField.getInt(boundary)
                if ((curFlags and forceBit) != 0) {
                    flagsField.setInt(boundary, curFlags and forceBit.inv())
                }
            }
            if (!succeeded) {
                boundary.requestLayout()
            }
        }
    }

    private fun countLines(text: CharSequence): Int {
        var lines = 1
        val len = text.length
        for (i in 0 until len) {
            if (text[i] == '\n') lines++
        }
        return lines
    }

    @JvmStatic
    fun registerFrameTickListener(context: Context?, listener: FrameTickListener) {
        if (context != null) {
            ensureScreenReceiver(context)
        }
        if (!tickListeners.contains(listener)) {
            tickListeners.add(listener)
        }
        BaseHook.registerHotReloadCleanup {
            unregisterFrameTickListener(listener)
        }
        rescheduleFrameTickListener(listener)
    }

    /** Re-arm an existing listener after its interval changes or its views return. */
    internal fun rescheduleFrameTickListener(listener: FrameTickListener) {
        runOnMainThread {
            if (!tickListeners.contains(listener)) return@runOnMainThread
            nextDueMap.remove(listener)
            if (!isScreenInteractive()) return@runOnMainThread
            val target = choreographer ?: Choreographer.getInstance().also { choreographer = it }
            if (frameScheduled) {
                target.removeFrameCallback(masterFrameCallback)
            }
            frameScheduled = true
            target.postFrameCallback(masterFrameCallback)
        }
    }

    @JvmStatic
    fun unregisterFrameTickListener(listener: FrameTickListener) {
        tickListeners.remove(listener)
        runOnMainThread {
            nextDueMap.remove(listener)
            if (tickListeners.isEmpty()) {
                pauseMasterTickerOnMainThread()
            }
        }
    }

    @JvmStatic
    fun registerScreenListener(context: Context?, listener: ScreenStateListener) {
        if (context != null) {
            ensureScreenReceiver(context)
        }
        if (!screenListeners.contains(listener)) {
            screenListeners.add(listener)
        }
        BaseHook.registerHotReloadCleanup {
            screenListeners.remove(listener)
        }
    }

    @JvmStatic
    fun unregisterScreenListener(listener: ScreenStateListener) {
        screenListeners.remove(listener)
    }

    @Synchronized
    private fun ensureScreenReceiver(context: Context) {
        val appCtx = context.applicationContext ?: context
        if (appContext == null) {
            appContext = appCtx
        }
        if (screenReceiver != null) return

        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm != null) {
            screenInteractive = pm.isInteractive
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_ON -> {
                        screenInteractive = true
                        controlCenterFullyExpanded = false
                        for (listener in screenListeners) {
                            runCatching { listener.onScreenOn() }
                        }
                        runOnMainThread {
                            nextDueMap.clear()
                            if (tickListeners.isNotEmpty() && isScreenInteractive()) {
                                val target = choreographer ?: Choreographer.getInstance().also { choreographer = it }
                                if (frameScheduled) {
                                    target.removeFrameCallback(masterFrameCallback)
                                }
                                frameScheduled = true
                                target.postFrameCallback(masterFrameCallback)
                            }
                        }
                    }
                    Intent.ACTION_SCREEN_OFF -> {
                        screenInteractive = false
                        controlCenterFullyExpanded = false
                        runOnMainThread {
                            pauseMasterTickerOnMainThread()
                        }
                        for (listener in screenListeners) {
                            runCatching { listener.onScreenOff() }
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        runCatching {
            appCtx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            screenReceiver = receiver
            BaseHook.registerReceiverHotReloadCleanup(appCtx, receiver)
            BaseHook.registerHotReloadCleanup {
                screenReceiver = null
                controlCenterFullyExpanded = false
                controlCenterHeaderViewRef = null
                visibilitySyncCallbacks.clear()
                appContext = null
                screenListeners.clear()
                tickListeners.clear()
                runOnMainThread {
                    pauseMasterTickerOnMainThread()
                }
            }
        }
    }
}