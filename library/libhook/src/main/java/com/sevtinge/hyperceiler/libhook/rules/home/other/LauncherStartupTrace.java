// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.home.other;

import android.util.Log;

import com.sevtinge.hyperceiler.libhook.BuildConfig;

import java.util.concurrent.atomic.AtomicBoolean;

/** Debug breadcrumbs for the main launcher only. Never pass preferences, paths or exception text. */
public enum LauncherStartupTrace {
    MODULE_ENTRY, PREFS_READY, PREFS_PENDING, PROBE, PROBE_FAILED,
    DEFERRED, BLOCKED, LOAD_BEGIN, LOAD_OK, LOAD_FAILED, CONFIG_RETURNED, SETUP_FAILED;

    private static volatile boolean enabled;
    private final AtomicBoolean emitted = new AtomicBoolean();

    public static void begin(String processName) {
        if (!BuildConfig.DEBUG) return;
        enabled = "com.miui.home".equals(processName);
        MODULE_ENTRY.record();
    }

    public void record() {
        if (!BuildConfig.DEBUG || !enabled || !emitted.compareAndSet(false, true)) return;
        try {
            Log.i("HCLauncherPath", name());
        } catch (Throwable ignored) {
            // An unavailable logger must not consume the launcher's actual load/recovery attempt.
        }
    }
}
