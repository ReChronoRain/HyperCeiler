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
import android.view.Choreographer
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import java.util.IdentityHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 状态栏指示器统一刷新基准、同帧 Choreographer 主时钟与亮/息屏状态协调器。
 *
 * 时钟指示器、网速指示器与电池指示器统一共享同一个主线程 Choreographer VSYNC 节拍，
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
            val activeSet = IdentityHashMap<FrameTickListener, Boolean>()

            for (listener in tickListeners) {
                val interval = runCatching { listener.getIntervalMs() }.getOrDefault(0L)
                if (interval <= 0L) continue
                activeSet[listener] = java.lang.Boolean.TRUE

                val due = nextDueMap[listener]
                if (due == null || nowMs >= due) {
                    runCatching { listener.onFrameTick(nowMs, due ?: nowMs) }
                    nextDueMap[listener] = computeNextBoundaryMs(nowMs, interval)
                }
            }

            val iter = nextDueMap.keys.iterator()
            while (iter.hasNext()) {
                if (!activeSet.containsKey(iter.next())) {
                    iter.remove()
                }
            }

            scheduleNextOnMainThread()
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

    private fun scheduleNextOnMainThread() {
        if (tickListeners.isEmpty() || !isScreenInteractive()) {
            return
        }
        val target = choreographer ?: Choreographer.getInstance().also { choreographer = it }
        val nowMs = System.currentTimeMillis()
        var minDue = Long.MAX_VALUE

        for (listener in tickListeners) {
            val interval = runCatching { listener.getIntervalMs() }.getOrDefault(0L)
            if (interval <= 0L) continue
            val due = nextDueMap[listener] ?: computeNextBoundaryMs(nowMs, interval).also {
                nextDueMap[listener] = it
            }
            if (due < minDue) {
                minDue = due
            }
        }

        if (minDue == Long.MAX_VALUE) return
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
        return target - now
    }

    /**
     * 计算当前距离下一个整周期边界的剩余毫秒数。
     */
    @JvmStatic
    fun msUntilNextBoundary(intervalMs: Long): Long {
        if (intervalMs <= 0L) return 0L
        val now = System.currentTimeMillis()
        val rem = Math.floorMod(now, intervalMs)
        return intervalMs - rem
    }

    @JvmStatic
    @JvmOverloads
    fun isScreenInteractive(context: Context? = null): Boolean {
        val ctx = context?.applicationContext ?: context ?: appContext
        if (ctx != null) {
            ensureScreenReceiver(ctx)
        }
        val pm = ctx?.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm != null) {
            val interactive = pm.isInteractive
            screenInteractive = interactive
            return interactive
        }
        return screenInteractive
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
        runOnMainThread {
            if (!isScreenInteractive()) return@runOnMainThread
            nextDueMap.remove(listener)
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