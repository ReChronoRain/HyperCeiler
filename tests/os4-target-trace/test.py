# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the real startup tracer with debug and release constants, without an Android device."""
import subprocess
import tempfile
from pathlib import Path

root = Path(__file__).resolve().parents[2]
base = root / 'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/base'
pkg = 'com.sevtinge.hyperceiler.libhook'
with tempfile.TemporaryDirectory() as tmp:
    work = Path(tmp)
    (work / 'Log.java').write_text('''
package android.util;
public class Log {
    public static java.util.List<String> seen = new java.util.ArrayList<>();
    public static int i(String tag, String message) {
        if (!tag.equals("HCTargetPath")) throw new AssertionError();
        seen.add(message);
        throw new IllegalStateException("logger unavailable");
    }
}''')
    (work / 'Test.java').write_text('''
package com.sevtinge.hyperceiler.libhook.base;
import static com.sevtinge.hyperceiler.libhook.base.TargetStartupTrace.*;
import com.sevtinge.hyperceiler.libhook.BuildConfig;
import android.util.Log;
import java.util.List;
class Test {
    public static void main(String[] args) {
        String id = "com.sevtinge.hyperceiler.libhook.rules.camera.CustomCameraColor";
        for (String p : new String[]{null,"com.android.camera:other","com.miui.home","android"}) {
            begin(p);
            rule(id, "INIT_BEGIN");
        }
        begin("com.android.camera");
        module("private", "TARGET_READY");
        module("module.preferences", "CONFIG_READY");
        module("module.target", "TARGET_READY");
        rule(id, "private");
        rule(id + "private", "INIT_COMPLETE");
        rule(null, "FAILURE");
        rule(id, null);
        rule(id, "INIT_COMPLETE");
        rule(id, "FAILURE");
        String camera = "com.sevtinge.hyperceiler.libhook.rules.camera.";
        rule(camera + "EnableLabOptions", "INIT_BEGIN");
        rule(camera + "UnlockSuperHighQuality", "INIT_COMPLETE");
        rule(camera + "UnlockTrackEyes", "CONDITION_NOT_MET");
        begin("com.miui.mediaeditor:photo_editor");
        rule("com.sevtinge.hyperceiler.libhook.rules.mediaeditor.UnlockCustomPhotoFrames", "INIT_BEGIN");
        String editor = "com.sevtinge.hyperceiler.libhook.rules.mediaeditor.";
        rule(editor + "UnlockAigc", "DEXKIT_DECLINED");
        rule(editor + "UnlockLeicaFilter", "INIT_COMPLETE");
        rule(editor + "UnlockAigc", "private");
        begin("other");
        rule(id, "INIT_COMPLETE");
        module("module.target", "MODULE_DISABLED");
        List<String> expected = BuildConfig.DEBUG
            ? List.of("ENTRY", "CONFIG_READY", "TARGET_READY", "TINT INIT_COMPLETE", "TINT FAILURE",
                "LAB INIT_BEGIN", "QUALITY INIT_COMPLETE", "EYES CONDITION_NOT_MET",
                "ENTRY", "FRAME INIT_BEGIN", "AIGC DEXKIT_DECLINED", "FILTER INIT_COMPLETE")
            : List.of();
        if (!expected.equals(Log.seen)) throw new AssertionError(Log.seen);
    }
}''')
    for debug in ('true', 'false'):
        (work / 'BuildConfig.java').write_text(
            f'package {pkg}; public class BuildConfig {{ public static final boolean DEBUG = {debug}; }}')
        subprocess.run(['javac', '-d', tmp, str(base / 'TargetStartupTrace.java'),
                        *map(str, work.glob('*.java'))], check=True)
        subprocess.run(['java', '-cp', tmp, pkg + '.base.Test'], check=True)
        print('PASS startup trace DEBUG=' + debug)
