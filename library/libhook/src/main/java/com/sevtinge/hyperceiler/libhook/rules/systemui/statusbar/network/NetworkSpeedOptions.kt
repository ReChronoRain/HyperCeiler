// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.network

import android.content.SharedPreferences
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import java.util.concurrent.atomic.AtomicBoolean

/** One set of formatting choices for both directions of a background sample. */
internal class NetworkSpeedOptions {
    class Values(
        val threshold: Long = NetworkSpeedPolicy.thresholdBytes(NetworkSpeedPolicy.DEFAULT_KIB),
        val hideSlow: Boolean = false,
        val hideTogether: Boolean = false,
        val swap: Boolean = false,
        val icon: Int = 2
    )

    private val dirty = AtomicBoolean(true)
    private var values = Values()
    private var source: SharedPreferences? = null

    // Remote preferences may deliver callbacks under a lock. Never read them in the callback.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key?.removePrefix("prefs_key_")) {
            null, THRESHOLD, HIDE, TOGETHER, SWAP, ICON -> dirty.set(true)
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

    /** Called only under NewNetworkSpeed's sample lock. Changes during a read invalidate the next sample. */
    fun current(): Values {
        if (!dirty.getAndSet(false)) return values
        try {
            values = Values(
                NetworkSpeedPolicy.thresholdBytes(PrefsBridge.getInt(THRESHOLD, NetworkSpeedPolicy.DEFAULT_KIB)),
                PrefsBridge.getBoolean(HIDE),
                PrefsBridge.getBoolean(TOGETHER),
                PrefsBridge.getBoolean(SWAP),
                PrefsBridge.getStringAsInt(ICON, 2)
            )
        } catch (_: RuntimeException) {
            // Keep a complete previous sample until the remote preferences become readable again.
            dirty.set(true)
        }
        return values
    }

    private companion object {
        const val PREFIX = "system_ui_statusbar_network_speed_"
        const val THRESHOLD = PREFIX + "hide_slow"
        const val HIDE = PREFIX + "hide"
        const val TOGETHER = PREFIX + "hide_all"
        const val SWAP = PREFIX + "swap_places"
        const val ICON = PREFIX + "icon"
    }
}
