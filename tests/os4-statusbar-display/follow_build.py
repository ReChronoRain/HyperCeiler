#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the production follow gate with four pairs of build flags. Requires JDK 17+."""
import itertools
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

ROOT = Path(__file__).resolve().parents[2] / 'library'
SRC = ROOT / 'libhook/src/main/java/com/sevtinge/hyperceiler/libhook'
FOLLOW = SRC / 'rules/systemui/statusbarfollow'
STUBS = {
    'Build.java': '''package android.os;
public class Build { public static class VERSION { public static int SDK_INT = 37; } }''',
    'DeviceHelper.java': '''package com.sevtinge.hyperceiler.libhook.utils.api;
public class DeviceHelper {
    public static class System {
        public static boolean hyper = true;
        public static boolean isHyperOSVersion(float v) { return hyper && v == 4f; }
    }
}''',
    'CrashScope.java': '''package com.sevtinge.hyperceiler.libhook.safecrash;
import java.util.Set;
public class CrashScope {
    public static Set<String> aliases = Set.of();
    public static Set<String> getCrashingAliases() { return aliases; }
}''',
    'PrefsBridge.java': '''package com.sevtinge.hyperceiler.common.utils;
import java.util.Set;
public class PrefsBridge {
    public static int reads;
    public static boolean fail;
    public static Set<String> enabled = Set.of();
    public static boolean getBoolean(String key, boolean fallback) {
        reads++;
        if (fail) throw new IllegalStateException();
        return enabled.contains(key) || fallback;
    }
}''',
    'Check.java': '''import android.os.Build;
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.safecrash.CrashScope;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbarfollow.*;
import java.util.Set;

class Check {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) {
        boolean ui = Boolean.parseBoolean(args[0]);
        boolean ready = ui && Boolean.parseBoolean(args[1]);
        String key = "system_ui_status_bar_follow_enable";
        check(StatusBarFollowPreferences.SHOW_SETTINGS == ui);
        check(StatusBarFollowPreferences.BUILD_READY == ready);
        check(!StatusBarFollowGate.enabled());
        PrefsBridge.enabled = Set.of(key);
        check(StatusBarFollowGate.enabled() == ready);
        for (String name : Set.of("home", "system_ui")) {
            PrefsBridge.enabled = Set.of(key, name + "_safe_mode_enable");
            check(!StatusBarFollowGate.enabled());
        }
        PrefsBridge.enabled = Set.of(key);
        for (String name : Set.of("home", "systemui")) {
            CrashScope.aliases = Set.of(name);
            check(!StatusBarFollowGate.enabled());
        }
        CrashScope.aliases = Set.of();
        Build.VERSION.SDK_INT = 36;
        check(!StatusBarFollowGate.enabled());
        Build.VERSION.SDK_INT = 37;
        DeviceHelper.System.hyper = false;
        check(!StatusBarFollowGate.enabled());
        DeviceHelper.System.hyper = true;
        PrefsBridge.fail = true;
        check(!StatusBarFollowGate.enabled());
        check((PrefsBridge.reads > 0) == ready);
        System.out.println("PASS client=" + ui + " ready=" + ready + " reads=" + PrefsBridge.reads);
    }
}'''
}


def run(ui, server):
    with TemporaryDirectory() as temp:
        files = dict(STUBS)
        files['BuildConfig.java'] = f"""package com.sevtinge.hyperceiler.common;
public class BuildConfig {{
    public static final boolean STATUS_BAR_FOLLOW_AVAILABLE = {ui};
    public static final boolean STATUS_BAR_FOLLOW_SERVER_AVAILABLE = {server};
}}"""
        for name, text in files.items():
            (Path(temp) / name).write_text(text, encoding='utf8')
        subprocess.run(['javac', '-encoding', 'UTF-8', '--release', '17', '-d', temp, *files,
                        FOLLOW / 'StatusBarFollowGate.java', FOLLOW / 'StatusBarFollowPreferences.java'],
                       cwd=temp, timeout=30, check=True)
        subprocess.run(['java', '-cp', temp, 'Check', ui, server], cwd=temp, timeout=15, check=True)


if __name__ == '__main__':
    for pair in itertools.product(('false', 'true'), repeat=2):
        run(*pair)
