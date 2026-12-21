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
package com.sevtinge.hyperceiler.libhook.rules.subscreencenter

import android.content.Context
import android.content.SharedPreferences

/** Shared by the settings activity, the card handler and MAML in the host process. */
internal class MusicAppPreferences(context: Context) {
    private val store = context.createDeviceProtectedStorageContext()
        .getSharedPreferences("hyper_back_screen_music", Context.MODE_PRIVATE)

    @Volatile
    var selection = MusicSelection(read("enabled"), read("disabled"))
        private set

    @Volatile
    var seen = read("seen")
        private set

    // Keep a strong reference because SharedPreferences stores listeners weakly.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "enabled", "disabled" -> selection = MusicSelection(read("enabled"), read("disabled"))
            "seen" -> seen = read("seen")
            null -> {
                selection = MusicSelection(read("enabled"), read("disabled"))
                seen = read("seen")
            }
        }
    }

    init {
        store.registerOnSharedPreferenceChangeListener(listener)
    }

    fun close() {
        store.unregisterOnSharedPreferenceChangeListener(listener)
    }

    private fun read(key: String) = store.getStringSet(key, null).orEmpty().toSet()

    @Synchronized
    fun change(pkg: String, allow: Boolean) {
        val next = selection.change(pkg, allow)
        store.edit().putStringSet("enabled", next.enabled).putStringSet("disabled", next.disabled).apply()
        selection = next
    }

    @Synchronized
    fun observe(packages: Collection<String>) {
        if (seen.containsAll(packages)) return
        seen = seen + packages
        store.edit().putStringSet("seen", seen).apply()
    }
}
