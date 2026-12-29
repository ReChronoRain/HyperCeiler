/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.libhook.base;

import android.util.Log;

import com.sevtinge.hyperceiler.libhook.BuildConfig;

/** Debug only. A startup stage is never evidence of a visible effect.
 * No preference data, arguments, exception text or process names enter logcat.
 */
final class TargetStartupTrace {
    private static final String RULE = "com.sevtinge.hyperceiler.libhook.rules.";
    private static volatile boolean active;
    private static volatile boolean systemUi;

    private TargetStartupTrace() {}

    static void begin(String process) {
        systemUi = BuildConfig.DEBUG && "com.android.systemui".equals(process);
        active = BuildConfig.DEBUG && ("com.android.camera".equals(process)
            || "com.android.settings".equals(process)
            || "com.android.systemui".equals(process)
            || "com.miui.mediaeditor".equals(process)
            || "com.miui.mediaeditor:photo_editor".equals(process));
        if (active) emit("ENTRY");
    }

    static void module(String id, String code) {
        if (!active) return;
        if ("module.preferences".equals(id) && "CONFIG_READY".equals(code)) emit("CONFIG_READY");
        if (systemUi && "module.tile".equals(id) && code != null) {
            switch (code) {
                case "BLEND CLASSIC", "BLEND BIONICS", "BLEND UNKNOWN", "BLEND DRAWABLE",
                     "BLEND ACCEPT", "BLEND DECLINE", "BLEND NO_PALETTE", "BLEND ERROR",
                     "BLEND GLASS_RETURN", "BLEND GLASS_MISSING" -> emit(code);
            }
        }
        if ("module.target".equals(id)) {
            if ("TARGET_READY".equals(code)) emit("TARGET_READY");
            if ("MODULE_DISABLED".equals(code)) emit("MODULE_DISABLED");
        }
    }

    static void rule(String id, String code) {
        if (!active || id == null || code == null) return;
        String name = switch (id) {
            case RULE + "camera.EnableLabOptions" -> "LAB";
            case RULE + "camera.UnlockSuperHighQuality" -> "QUALITY";
            case RULE + "camera.UnlockTrackEyes" -> "EYES";
            case RULE + "camera.MaxScreenBrightness" -> "BRIGHT";
            case RULE + "camera.CustomCameraColor" -> "TINT";
            case RULE + "mediaeditor.UnlockCustomPhotoFrames" -> "FRAME";
            case RULE + "mediaeditor.UnlockAigc" -> "AIGC";
            case RULE + "mediaeditor.UnlockLeicaFilter" -> "FILTER";
            case RULE + "mediaeditor.UnlockMinimumCropLimit2" -> "CROP";
            case RULE + "various.system.MiuiAppNoOverScroll" -> "BOUNCE";
            case RULE + "systemui.controlcenter.media3.MediaSeekBar" -> "SEEK";
            case RULE + "systemui.controlcenter.media3.MediaViewSize" -> "TIME";
            case RULE + "systemui.plugin.NewPluginHelperKt" -> "PLUGIN";
            default -> null;
        };
        if (name == null) return;
        switch (code) {
            case "CONDITION_NOT_MET", "DEXKIT_BEGIN", "DEXKIT_DECLINED",
                 "INIT_BEGIN", "INIT_COMPLETE", "FAILURE" -> emit(name + " " + code);
        }
    }

    private static void emit(String code) {
        try {
            Log.i("HCTargetPath", code);
        } catch (Throwable ignored) {
            // Diagnostics must never interfere with target startup.
        }
    }
}
