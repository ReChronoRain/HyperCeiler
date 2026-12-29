// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.network

import android.content.SharedPreferences
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import java.util.concurrent.atomic.AtomicBoolean

/** 同一份后台采样的上下行使用相同的格式选项。 */
internal class NetworkSpeedOptions {
    class Values(
        val swap: Boolean = false,
        val icon: Int = 2
    )

    private val dirty = AtomicBoolean(true)
    private var values = Values()
    private var source: SharedPreferences? = null

    // 远端偏好通知可能持锁，不在回调中读取设置。
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key?.removePrefix("prefs_key_")) {
            null, SWAP, ICON -> dirty.set(true)
        }
    }

    fun observe(prefs: SharedPreferences?) {
        if (prefs == null || source != null) return
        prefs.registerOnSharedPreferenceChangeListener(listener)
        source = prefs
        dirty.set(true)
    }

    fun close() {
        val prefs = source
        source = null
        runCatching { prefs?.unregisterOnSharedPreferenceChangeListener(listener) }
        dirty.set(true)
    }

    /** 仅在网速采样锁内调用。读取期间的变更由下次采样处理。 */
    fun current(): Values {
        if (!dirty.getAndSet(false)) return values
        try {
            values = Values(
                PrefsBridge.getBoolean(SWAP),
                PrefsBridge.getStringAsInt(ICON, 2)
            )
        } catch (_: RuntimeException) {
            // 读取失败时保留完整的上一份配置，下次采样重试。
            dirty.set(true)
        }
        return values
    }

    private companion object {
        const val PREFIX = "system_ui_statusbar_network_speed_"
        const val SWAP = PREFIX + "swap_places"
        const val ICON = PREFIX + "icon"
    }
}
