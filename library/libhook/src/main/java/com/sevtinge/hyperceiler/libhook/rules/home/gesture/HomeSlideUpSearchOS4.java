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
package com.sevtinge.hyperceiler.libhook.rules.home.gesture;

import android.content.SharedPreferences;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.rules.home.other.NativeHomeHooksOS4;

/**
 * Restores the slide-up global search gesture on HyperOS 4 launcher 8.01.
 *
 * <p>The launcher is a HyperOS Runtime (Flutter/Dart + Rust) process; the
 * region-gate patches and the Dart touch hook live in the native module
 * ({@code home_slideup_search.cpp}) and are driven by the preference
 * {@code home_slideup_global_search}. This rule only forwards the preference
 * to the native side and keeps it in sync when the user toggles it.
 */
public class HomeSlideUpSearchOS4 extends BaseHook {

    private static final String TAG = "HomeSlideUpSearchOS4";
    private static final String PREF_KEY = "home_slideup_global_search";
    private static final String STORAGE_KEY = "prefs_key_" + PREF_KEY;

    private static final SharedPreferences.OnSharedPreferenceChangeListener LISTENER =
        (preferences, key) -> {
            if (key == null || STORAGE_KEY.equals(key)) sync();
        };

    @Override
    public void init() {
        // The native library is what actually installs the patches and the hook.
        NativeHomeHooksOS4.INSTANCE.init();
        sync();
        try {
            SharedPreferences preferences = PrefsBridge.getSharedPreferences();
            if (preferences != null) {
                preferences.registerOnSharedPreferenceChangeListener(LISTENER);
                registerHotReloadCleanup(() -> {
                    try {
                        SharedPreferences current = PrefsBridge.getSharedPreferences();
                        if (current != null) current.unregisterOnSharedPreferenceChangeListener(LISTENER);
                    } catch (Throwable ignored) {
                    }
                });
            }
        } catch (Throwable t) {
            XposedLog.w(TAG, "preference listener unavailable: " + t);
        }
    }

    private static void sync() {
        boolean enabled = PrefsBridge.getBoolean(PREF_KEY, false);
        try {
            NativeHomeHooksOS4.INSTANCE.setSlideUpSearchEnabled(enabled);
        } catch (Throwable t) {
            XposedLog.w(TAG, "native push failed: " + t);
        }
    }
}
