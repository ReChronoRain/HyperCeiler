// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.home.other;

import android.util.Log;
import com.sevtinge.hyperceiler.libhook.BuildConfig;

import java.util.List;
import java.util.stream.IntStream;

public class LauncherStartupTraceTest {
    public static void main(String[] args) {
        LauncherStartupTrace.LOAD_BEGIN.record();
        for (String name : new String[]{null, "android", "com.miui.home:aux", "com.miui.homex"}) {
            LauncherStartupTrace.begin(name);
            LauncherStartupTrace.PROBE.record();
        }
        if (!Log.lines.isEmpty()) throw new AssertionError("unexpected launcher trace");
        LauncherStartupTrace.begin("com.miui.home");
        LauncherStartupTrace.DEFERRED.record();
        IntStream.range(0, 64).parallel().forEach(i -> LauncherStartupTrace.LOAD_BEGIN.record());
        LauncherStartupTrace.begin("com.miui.home");
        Log.fail = true;
        LauncherStartupTrace.LOAD_OK.record();
        Log.fail = false;
        LauncherStartupTrace.CONFIG_RETURNED.record();
        var expected = BuildConfig.DEBUG ? List.of("HCLauncherPath/MODULE_ENTRY",
            "HCLauncherPath/DEFERRED", "HCLauncherPath/LOAD_BEGIN", "HCLauncherPath/CONFIG_RETURNED")
            : List.of();
        if (!Log.lines.equals(expected)) throw new AssertionError(Log.lines);
        System.out.println("PASS launcher trace main process, load recovery, bounded and logger failure debug="
            + BuildConfig.DEBUG);
    }
}
