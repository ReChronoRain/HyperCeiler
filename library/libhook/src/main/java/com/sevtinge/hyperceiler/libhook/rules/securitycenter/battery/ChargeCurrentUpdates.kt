// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import java.util.concurrent.ForkJoinPool

/** 只跟随这一页的窗口。界面状态和写入均在主线程，后台只读电流。 */
internal class ChargeCurrentUpdates(
    private val window: View,
    private val visible: () -> Boolean,
    private val read: () -> String,
    private val display: (String) -> Unit,
    private val displayVoltage: (Int) -> Unit
) : View.OnAttachStateChangeListener, ViewTreeObserver.OnWindowFocusChangeListener {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var closed = false
    private var generation = 0
    private var pending = false
    private var watching: ViewTreeObserver? = null
    private val tick = Runnable { poll() }
    private var voltageReceiver: BroadcastReceiver? = null
    private var voltageUnavailable = false

    fun start() {
        check(Looper.myLooper() == Looper.getMainLooper())
        if (closed) return
        window.addOnAttachStateChangeListener(this)
        if (window.isAttachedToWindow) onViewAttachedToWindow(window)
    }

    override fun onViewAttachedToWindow(view: View) {
        if (closed || watching != null) return
        watching = view.viewTreeObserver.also { it.addOnWindowFocusChangeListener(this) }
        onWindowFocusChanged(view.hasWindowFocus())
    }

    override fun onViewDetachedFromWindow(view: View) {
        onWindowFocusChanged(false)
        watching?.takeIf { it.isAlive }?.removeOnWindowFocusChangeListener(this)
        watching = null
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        generation++
        main.removeCallbacks(tick)
        if (!hasFocus) stopVoltage()
        if (!closed && hasFocus && !pending) main.post(tick)
    }

    private fun active() = !closed && watching != null && window.isAttachedToWindow &&
        window.hasWindowFocus() && window.isShown && runCatching(visible).getOrDefault(false)

    // 电压使用系统粘性广播，不随电流计时器反复查询电池状态。
    private fun startVoltage() {
        if (voltageReceiver != null || voltageUnavailable) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != Intent.ACTION_BATTERY_CHANGED) return
                synchronized(this@ChargeCurrentUpdates) {
                    if (voltageReceiver !== this || !active()) return
                    val mv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
                    if (mv > 0) runCatching { displayVoltage(mv) }
                }
            }
        }
        voltageReceiver = receiver
        try {
            window.context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                Context.RECEIVER_NOT_EXPORTED)
        } catch (_: RuntimeException) {
            // 注册失败沿用原页面快照，不按秒重试。
            voltageReceiver = null
            voltageUnavailable = true
        }
    }

    private fun stopVoltage() {
        val receiver = voltageReceiver ?: return
        voltageReceiver = null
        runCatching { window.context.unregisterReceiver(receiver) }
    }

    private fun later() {
        if (!closed && watching != null && window.hasWindowFocus()) {
            main.removeCallbacks(tick)
            main.postDelayed(tick, 1000L)
        }
    }

    private fun poll() {
        if (pending) return
        if (!active()) {
            stopVoltage()
            later()
            return
        }
        startVoltage()
        pending = true
        val token = generation
        try {
            // 共享现有线程池。即使读取很慢，也不排队堆积采样请求。
            ForkJoinPool.commonPool().execute {
                val value = if (closed) null else runCatching(read).getOrNull()
                if (!closed) main.post {
                    pending = false
                    synchronized(this@ChargeCurrentUpdates) {
                        if (token == generation && value != null && active()) runCatching { display(value) }
                    }
                    later()
                }
            }
        } catch (_: RuntimeException) {
            pending = false
            later()
        }
    }

    // 热重载可从其他线程进入。先令旧结果失效，再由主线程拆除窗口监听。
    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        main.removeCallbacks(tick)
        if (Looper.myLooper() == Looper.getMainLooper()) detach() else main.post { detach() }
    }

    private fun detach() {
        window.removeOnAttachStateChangeListener(this)
        onViewDetachedFromWindow(window)
    }
}
