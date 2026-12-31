// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.network

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** 系统图标管理器在布局载入后改写宽度，保留其原有布局参数类型。 */
internal class NetworkSpeedWidthOS4(private var requestedDp: Int) {
    private class Change(
        val params: WeakReference<ViewGroup.LayoutParams>,
        val original: Int,
        val applied: Int
    )

    private val tracked = WeakHashMap<View, Change?>()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var owner: SharedPreferences? = null
    @Volatile private var closed = false

    // 远端回调可能持有监听器锁，切换到主线程后再读已提交的值。
    private val refresh = Runnable(::refreshWidth)

    private fun refreshWidth() {
        val source = owner ?: return
        val value = runCatching {
            if (source.getBoolean("prefs_key_$ENABLED", false)) source.getInt("prefs_key_$WIDTH", 10)
            else 10
        }.getOrNull() ?: return
        if (closed || source !== owner) return
        requestedDp = value
        tracked.keys.toList().forEach(::apply)
    }

    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key?.removePrefix("prefs_key_")) {
            null, WIDTH, ENABLED -> {
                main.removeCallbacks(refresh)
                main.post(refresh)
            }
        }
    }

    fun observe(source: SharedPreferences?) {
        if (closed || source == null || owner != null) return
        source.registerOnSharedPreferenceChangeListener(listener)
        owner = source
        main.post(refresh)
    }

    fun apply(view: View) {
        if (!closed) update(view, requestedDp)
    }

    private fun update(view: View, widthDp: Int) {
        if (view.tag == "slot_text_icon") return
        val params = view.layoutParams ?: return
        val old = tracked[view]?.takeIf { it.params.get() === params && it.applied == params.width }
        if (widthDp !in 11..150) {
            if (view.parent != null || tracked.containsKey(view)) tracked[view] = null
            if (old != null) {
                params.width = old.original
                view.layoutParams = params
            }
            return
        }
        if (view.parent == null || !view.isAttachedToWindow) return
        val px = (view.resources.displayMetrics.density * widthDp).toInt()
        if (px <= 0) return
        if (params.width == px) {
            tracked[view] = old
            return
        }
        tracked[view] = Change(WeakReference(params), old?.original ?: params.width, px)
        params.width = px
        view.layoutParams = params
    }

    fun close() {
        closed = true
        val source = owner
        owner = null
        runCatching { source?.unregisterOnSharedPreferenceChangeListener(listener) }
        main.removeCallbacks(refresh)
        val restore = Runnable {
            tracked.keys.toList().forEach { update(it, 10) }
            tracked.clear()
        }
        if (Looper.myLooper() == main.looper) restore.run() else main.post(restore)
    }

    private companion object {
        const val WIDTH = "system_ui_statusbar_network_speed_fixedcontent_width"
        const val ENABLED = "system_ui_statusbar_network_speed_all_status_enable"
    }
}
