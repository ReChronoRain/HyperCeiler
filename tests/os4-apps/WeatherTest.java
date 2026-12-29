// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.weather;

import android.content.ContentResolver;
import android.content.Context;
import android.content.AttributionSource;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Parcel;
import android.os.SystemClock;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import java.lang.reflect.Method;

public final class WeatherTest {
    public static void main(String[] args) throws Exception {
        checkDisplayLevel();
        checkVisualOptions();
        WeatherNativeEndpointOS4 endpoint = new WeatherNativeEndpointOS4();
        Method register = WeatherNativeEndpointOS4.class.getDeclaredMethod(
            "registerPrefObserver", WeatherNativeEndpointOS4.class);
        register.setAccessible(true);
        check(register.invoke(null, endpoint) != null);
        check(endpoint.refreshFromProvider(81));
        check(endpoint.readSnapshot(81).deviceLevel() == 2);
        check(endpoint.readSnapshot(82).available() == 0);

        String prefix = "content://com.sevtinge.hyperceiler.provider.sharedprefs/pref/string/";
        ContentResolver.observer.onChange(false, Uri.parse(prefix + "prefs_key_home_layout"));
        check(endpoint.readSnapshot(81).deviceLevel() == 2);

        ContentResolver.weather.put("prefs_key_weather_card_display_type", "2");
        ContentResolver.observer.onChange(false, Uri.parse(prefix + "prefs_key_weather_card_display_type"));
        check(endpoint.readSnapshot(81).available() == 0);
        check(endpoint.refreshFromProvider(81) && endpoint.readSnapshot(81).cardType() == 2);
        ContentResolver.weather.put("prefs_key_weather_unlock_blur", true);
        ContentResolver.observer.onChange(false, Uri.parse(prefix.replace("/string/", "/boolean/")
            + "prefs_key_weather_unlock_blur"));
        check(endpoint.readSnapshot(81).available() == 0);
        check(endpoint.refreshFromProvider(81) && endpoint.readSnapshot(81).blur() == 1);
        check(endpoint.readSnapshot(81).cardType() == 2);

        // Simulate a pref change after obtaining the cursor but before publication.
        ContentResolver.duringQuery = () -> {
            ContentResolver.level = 1;
            ContentResolver.observer.onChange(false, Uri.parse(prefix + "prefs_key_weather_device_level"));
        };
        check(!endpoint.refreshFromProvider(81));
        check(endpoint.readSnapshot(81).available() == 0);
        ContentResolver.duringQuery = null;
        check(endpoint.refreshFromProvider(81));
        check(endpoint.readSnapshot(81).deviceLevel() == 1);

        ContentResolver.observer.onChange(false, Uri.parse(prefix + "prefs_key_allow_hook"));
        check(endpoint.readSnapshot(81).flags() == 0);
        ContentResolver.allow = false;
        check(endpoint.refreshFromProvider(81));
        check(endpoint.readSnapshot(81).available() == 1);
        check(endpoint.readSnapshot(81).flags() == 0);
        ContentResolver.observer.onChange(false, null);
        check(endpoint.readSnapshot(81).available() == 0);
        endpoint.retire();
        check(!endpoint.refreshFromProvider(81));
        System.out.println("PASS: weather observer, interleaved provider read, invalidation, recovery and retirement");
        checkColdPidRecovery();
        checkSupersededReads();
        checkObserverRecovery();
        checkObservedDeadline();
    }

    // Wait for the real worker to finish its attempt before advancing simulated time.
    private static WeatherNativeEndpointOS4.Snapshot poll(WeatherNativeEndpointOS4 endpoint,
            int pid, int elapsedMs, int queries) throws Exception {
        Binder.pid = pid;
        SystemClock.now += elapsedMs * 1_000_000L;
        var reply = endpoint.receive(new Parcel(), 0);
        var monitor = WeatherNativeEndpointOS4.class.getDeclaredField("WORKER_LOCK");
        var pending = WeatherNativeEndpointOS4.class.getDeclaredField("refreshPid");
        monitor.setAccessible(true);
        pending.setAccessible(true);
        long limit = System.nanoTime() + 3_000_000_000L;
        while (true) {
            synchronized (monitor.get(null)) {
                if (pending.getInt(endpoint) == 0) break;
            }
            if (System.nanoTime() >= limit) throw new AssertionError("weather query timeout");
            Thread.sleep(1);
        }
        if (ContentResolver.queries != queries) throw new AssertionError(
            "PID " + pid + ": expected " + queries + " queries, got " + ContentResolver.queries);
        return reply;
    }

    private static void checkColdPidRecovery() throws Exception {
        var endpoint = new WeatherNativeEndpointOS4((uid, pid) -> uid == 10123 && pid >= 81 && pid <= 83);
        Runnable fail = () -> { throw new IllegalStateException("provider unavailable"); };
        ContentResolver.queries = 0;
        ContentResolver.allow = true;
        endpoint.activate();
        try {
            ContentResolver.duringQuery = fail;
            poll(endpoint, 81, 0, 1);
            poll(endpoint, 81, 250, 2);
            ContentResolver.duringQuery = null;
            check(poll(endpoint, 82, 249, 2).available() == 0);
            check(poll(endpoint, 84, 1, 2).available() == 0); // Unverified PID cannot consume the retry.
            poll(endpoint, 82, 0, 3);
            check(poll(endpoint, 82, 50, 3).flags() == 1);

            // A different caller must not inherit the previous PID's authorized snapshot.
            ContentResolver.allow = false;
            check(poll(endpoint, 83, 0, 3).available() == 0);
            poll(endpoint, 83, 250, 4);
            var denied = endpoint.readSnapshot(83);
            check(denied.available() == 1 && denied.flags() == 0 && denied.deviceLevel() == 3);
            check(endpoint.readSnapshot(82).available() == 0);

            // Another outage. Only one early attempt across all process changes.
            ContentResolver.duringQuery = fail;
            ContentResolver.observer.onChange(false, null);
            poll(endpoint, 83, 250, 5);
            poll(endpoint, 83, 250, 6);
            poll(endpoint, 83, 250, 6);
            poll(endpoint, 82, 0, 7);
            poll(endpoint, 82, 250, 7);
            poll(endpoint, 81, 2749, 7);
            ContentResolver.duringQuery = null;
            ContentResolver.allow = true;
            poll(endpoint, 81, 30_000, 8);
            check(endpoint.readSnapshot(81).flags() == 1);
        } finally {
            endpoint.retire();
            ContentResolver.duringQuery = null;
            Binder.pid = 81;
        }
        System.out.println("PASS: weather cold PID retry, global throttle, authorization and recovery");
    }

    private enum RefreshCase { TWO_EDITS, ONGOING_EDITS, FIRST_FAILED, SECOND_FAILED, EXPIRED, NEW_PROCESS }

    private static void checkSupersededReads() throws Exception {
        String card = "prefs_key_weather_card_display_type";
        String blur = "prefs_key_weather_unlock_blur";
        String prefix = "content://com.sevtinge.hyperceiler.provider.sharedprefs/pref/";
        for (var scenario : RefreshCase.values()) {
            int secondPid = scenario == RefreshCase.NEW_PROCESS ? 82 : 81;
            var endpoint = new WeatherNativeEndpointOS4((uid, pid) -> uid == 10123 && (pid == 81 || pid == 82));
            ContentResolver.queries = 0;
            ContentResolver.allow = true;
            ContentResolver.weather.clear();
            endpoint.activate();
            try {
                // The fixture builds the cursor before this callback runs. Both reads
                // are already obsolete by the time the worker can publish them.
                ContentResolver.duringQuery = () -> {
                    int count = ContentResolver.queries;
                    if ((scenario == RefreshCase.FIRST_FAILED && count == 1)
                            || (scenario == RefreshCase.SECOND_FAILED && count == 2))
                        throw new IllegalStateException("provider unavailable");
                    if (count == 1) {
                        ContentResolver.weather.put(card, "2");
                        ContentResolver.observer.onChange(false, Uri.parse(prefix + "string/" + card));
                    } else if (count == 2 || scenario == RefreshCase.ONGOING_EDITS) {
                        ContentResolver.weather.put(blur, true);
                        ContentResolver.observer.onChange(false, Uri.parse(prefix + "boolean/" + blur));
                        if (scenario == RefreshCase.EXPIRED) SystemClock.now += 5_000_000_000L;
                    }
                };
                poll(endpoint, 81, 0, 1);
                check(endpoint.readSnapshot(81).available() == 0);
                poll(endpoint, secondPid, 250, 2);
                check(endpoint.readSnapshot(secondPid).available() == 0);
                check(poll(endpoint, secondPid, 499, 2).available() == 0);
                if (scenario == RefreshCase.TWO_EDITS) {
                    poll(endpoint, 81, 1, 3);
                    var result = poll(endpoint, 81, 50, 3);
                    check(result.available() == 1 && result.flags() == 1);
                    check(result.cardType() == 2 && result.blur() == 1);
                    check(endpoint.readSnapshot(82).available() == 0);
                } else if (scenario == RefreshCase.ONGOING_EDITS) {
                    poll(endpoint, 81, 1, 3);
                    check(poll(endpoint, 81, 2999, 3).available() == 0);
                    ContentResolver.duringQuery = null;
                    poll(endpoint, 81, 1, 4);
                    check(endpoint.readSnapshot(81).available() == 1);
                } else {
                    // Outages, expired reads and different processes keep the 3s backoff.
                    check(poll(endpoint, secondPid, 2500, 2).available() == 0);
                    ContentResolver.duringQuery = null;
                    poll(endpoint, secondPid, 1, 3);
                    check(endpoint.readSnapshot(secondPid).available() == 1);
                    if (secondPid != 81) check(endpoint.readSnapshot(81).available() == 0);
                }
            } finally {
                endpoint.retire();
                ContentResolver.duringQuery = null;
                ContentResolver.weather.clear();
                Binder.pid = 81;
            }
        }
        System.out.println("PASS: weather superseded reads, bounded third attempt and unchanged failure backoff");
    }

    private static void awaitWorkerShutdown() throws Exception {
        var monitor = WeatherNativeEndpointOS4.class.getDeclaredField("WORKER_LOCK");
        var worker = WeatherNativeEndpointOS4.class.getDeclaredField("worker");
        monitor.setAccessible(true);
        worker.setAccessible(true);
        long limit = System.nanoTime() + 3_000_000_000L;
        while (true) {
            synchronized (monitor.get(null)) {
                if (worker.get(null) == null) return;
            }
            if (System.nanoTime() >= limit) throw new AssertionError("weather worker retained");
            Thread.sleep(1);
        }
    }

    private enum ObserverCase { LIVE, EXPIRED, OUTAGE, PERMANENT, EDIT, RETIRE_REGISTER, RETIRE_QUERY }

    private static void checkObserverRecovery() throws Exception {
        String card = "prefs_key_weather_card_display_type";
        String blur = "prefs_key_weather_unlock_blur";
        Uri changed = Uri.parse("content://com.sevtinge.hyperceiler.provider.sharedprefs/pref/boolean/" + blur);
        awaitWorkerShutdown();
        for (var scenario : ObserverCase.values()) {
            var endpoint = new WeatherNativeEndpointOS4((uid, pid) -> uid == 10123 && pid == 81);
            var next = new WeatherNativeEndpointOS4((uid, pid) -> uid == 10123 && pid == 81);
            ContentResolver.queries = ContentResolver.registers = ContentResolver.unregisters = 0;
            ContentResolver.failures = scenario == ObserverCase.PERMANENT ? 99 : 1;
            ContentResolver.allow = true;
            ContentResolver.weather.put(card, "2");
            endpoint.activate();
            try {
                poll(endpoint, 82, 0, 0);
                check(ContentResolver.registers == 0);
                if (scenario == ObserverCase.OUTAGE)
                    ContentResolver.duringQuery = () -> { throw new IllegalStateException("provider unavailable"); };
                poll(endpoint, 81, 0, 1);
                ContentResolver.duringQuery = null;
                check(ContentResolver.observer == null && ContentResolver.registers == 1);
                if (scenario == ObserverCase.OUTAGE) {
                    poll(endpoint, 81, 249, 1);
                    check(ContentResolver.registers == 1);
                    poll(endpoint, 81, 1, 2);
                    check(ContentResolver.observer != null && endpoint.readSnapshot(81).flags() == 1);
                } else if (scenario == ObserverCase.PERMANENT) {
                    for (int n = 2; n <= 9; n++) poll(endpoint, 81, 1500, n);
                    check(ContentResolver.registers == 2 && ContentResolver.observer == null);
                    check(endpoint.readSnapshot(81).flags() == 1);
                } else if (scenario == ObserverCase.RETIRE_REGISTER || scenario == ObserverCase.RETIRE_QUERY) {
                    android.database.ContentObserver[] previous = {null};
                    Runnable retire = () -> {
                        previous[0] = ContentResolver.observer;
                        endpoint.retire();
                        next.activate();
                    };
                    boolean registering = scenario == ObserverCase.RETIRE_REGISTER;
                    if (registering) ContentResolver.duringRegister = retire;
                    else ContentResolver.duringQuery = retire;
                    poll(endpoint, 81, 1500, registering ? 1 : 2);
                    ContentResolver.duringQuery = ContentResolver.duringRegister = null;
                    awaitWorkerShutdown();
                    check(ContentResolver.observer == null && ContentResolver.unregisters == 1);
                    check(endpoint.readSnapshot(81).available() == 0 && previous[0] != null);
                    poll(next, 81, 0, registering ? 2 : 3);
                    previous[0].onChange(false, null);
                    check(ContentResolver.registers == 3 && next.readSnapshot(81).flags() == 1);
                } else {
                    check(endpoint.readSnapshot(81).cardType() == 2);
                    ContentResolver.weather.put(card, "3");
                    int[] during = {-1};
                    ContentResolver.duringQuery = () -> {
                        during[0] = endpoint.readSnapshot(81).available();
                        if (scenario == ObserverCase.EDIT) {
                            ContentResolver.allow = false;
                            ContentResolver.observer.onChange(false, null);
                        }
                    };
                    poll(endpoint, 81, scenario == ObserverCase.EXPIRED ? 6000 : 1500, 2);
                    ContentResolver.duringQuery = null;
                    check(during[0] == 0 && ContentResolver.registers == 2 && ContentResolver.observer != null);
                    if (scenario == ObserverCase.EDIT) {
                        check(endpoint.readSnapshot(81).available() == 0);
                        poll(endpoint, 81, 250, 3);
                        check(endpoint.readSnapshot(81).available() == 1 && endpoint.readSnapshot(81).flags() == 0);
                    } else {
                        check(endpoint.readSnapshot(81).cardType() == 3);
                        ContentResolver.weather.put(blur, true);
                        ContentResolver.observer.onChange(false, changed);
                        check(endpoint.readSnapshot(81).available() == 0);
                        poll(endpoint, 81, 250, 3);
                        poll(endpoint, 81, 6000, 3);
                        check(endpoint.readSnapshot(81).blur() == 1 && ContentResolver.registers == 2);
                    }
                }
            } finally {
                endpoint.retire();
                next.retire();
                awaitWorkerShutdown();
                check(ContentResolver.observer == null);
                ContentResolver.duringQuery = ContentResolver.duringRegister = null;
                ContentResolver.failures = 0;
                ContentResolver.allow = true;
                ContentResolver.weather.clear();
            }
        }
        System.out.println("PASS: weather observer recovery, lease expiry, bounded fallback and owner retirement");
    }

    private static void checkObservedDeadline() throws Exception {
        for (int status : new int[] {1, 0, -1, -2, 2}) {
            var endpoint = new WeatherNativeEndpointOS4((uid, pid) -> uid == 10123 && pid == 81);
            Context.enabled = status;
            Context.lookups = ContentResolver.queries = 0;
            ContentResolver.weather.put("prefs_key_weather_card_display_type", "3");
            ContentResolver.weather.put("prefs_key_weather_unlock_blur", true);
            endpoint.activate();
            try {
                long start = SystemClock.now;
                poll(endpoint, 81, 0, 1);
                var first = poll(endpoint, 81, 50, 1);
                check(first.flags() == 1 && first.deadline() == start + 5_000_000_000L);
                check(poll(endpoint, 81, 1500, 1).deadline() == first.deadline());
                check(poll(endpoint, 81, 1500, 1).deadline() == first.deadline());
                check(Context.lookups == 0 && endpoint.readSnapshot(82).available() == 0);
                if (status == 2) Context.duringPackage = () -> ContentResolver.observer.onChange(false, null);
                var next = poll(endpoint, 81, 1500, 1);
                check(Context.lookups == 1);
                if (status == 1) {
                    check(next.deadline() == SystemClock.now + 1_750_000_000L);
                    check(next.epoch() == first.epoch() && next.revision() == first.revision());
                    check(next.cardType() == 3 && next.blur() == 1);
                    var renewed = poll(endpoint, 81, 1500, 1);
                    check(Context.lookups == 2 && next.deadline() > SystemClock.now);
                    check(renewed.deadline() == SystemClock.now + 5_000_000_000L);
                    ContentResolver.observer.onChange(false, null);
                    check(endpoint.readSnapshot(81).available() == 0);
                } else if (status == -1) {
                    check(next.deadline() == first.deadline());
                } else {
                    check(next.available() == 0 && next.deadline() == 0);
                }
            } finally {
                endpoint.retire();
                awaitWorkerShutdown();
                Context.enabled = 1;
                Context.duringPackage = null;
                ContentResolver.weather.clear();
            }
        }
        var unobserved = new WeatherNativeEndpointOS4();
        long start = SystemClock.now;
        check(unobserved.refreshFromProvider(81));
        SystemClock.now += 4_550_000_000L;
        check(unobserved.readSnapshot(81).deadline() == start + 5_000_000_000L);
        SystemClock.now += 450_000_000L;
        check(unobserved.readSnapshot(81).available() == 0);
        unobserved.retire();
        System.out.println("PASS: observed first deadline, module state, revocation, expiry and unchanged query count");
    }

    private static void checkVisualOptions() {
        var endpoint = new WeatherNativeEndpointOS4();
        var prefs = ContentResolver.weather;
        String level = "prefs_key_weather_device_level";
        String card = "prefs_key_weather_card_display_type";
        String blur = "prefs_key_weather_unlock_blur";
        for (String mode : new String[] {"0", "2", "3"}) {
            for (boolean enabled : new boolean[] {false, true}) {
                prefs.put(card, mode);
                prefs.put(blur, enabled);
                check(endpoint.refreshFromProvider(81));
                var snapshot = endpoint.readSnapshot(81);
                check(snapshot.flags() == 1 && snapshot.cardType() == Integer.parseInt(mode));
                check(snapshot.blur() == (enabled ? 1 : 0));
            }
        }
        for (Object invalid : new Object[] {"1", "+2", "03", "unknown", true, 3}) {
            prefs.put(card, invalid);
            check(endpoint.refreshFromProvider(81));
            var snapshot = endpoint.readSnapshot(81);
            check(snapshot.cardType() == 0 && snapshot.blur() == 1 && snapshot.deviceLevel() == 2);
        }
        prefs.put(card, "3");
        prefs.put(blur, "true");
        check(endpoint.refreshFromProvider(81));
        check(endpoint.readSnapshot(81).cardType() == 3 && endpoint.readSnapshot(81).blur() == 0);
        prefs.put(blur, true);
        prefs.put(level, "invalid");
        check(endpoint.refreshFromProvider(81));
        var snapshot = endpoint.readSnapshot(81);
        check(snapshot.deviceLevel() == 3 && snapshot.cardType() == 3 && snapshot.blur() == 1);

        for (String key : new String[] {"allow_hook", "framework_api_allow_hook", "framework_check_version_code"}) {
            prefs.put("prefs_key_" + key, "invalid");
            check(!endpoint.refreshFromProvider(81));
            check(endpoint.readSnapshot(81).flags() == 0);
            prefs.remove("prefs_key_" + key);
        }
        prefs.put("prefs_key_allow_hook", false);
        check(endpoint.refreshFromProvider(81));
        snapshot = endpoint.readSnapshot(81);
        check(snapshot.flags() == 0 && snapshot.cardType() == 0 && snapshot.blur() == 0);
        prefs.clear();
        endpoint.retire();
        System.out.println("PASS: independent weather card, material and animation choices, strict authorization");
    }

    private static void checkDisplayLevel() {
        var endpoint = new WeatherNativeEndpointOS4((uid, pid) -> uid == 10123 && pid == 81);
        var source = new AttributionSource();
        var args = new Object[] { source, "settings", "GET_system", "deviceLevelList", null };
        var original = new Bundle();
        original.putString("value", "v:1,c:3,g:3");
        original.putString("other", "unchanged");
        var prefs = PrefsBridge.prefs;
        String key = "prefs_key_weather_device_level";
        prefs.put(key, "0");
        check(WeatherDisplayLevelOS4.forWeather(args, original, endpoint) == null);
        prefs.put("prefs_key_allow_hook", true);
        for (int i = 0; i <= 1; i++) {
            prefs.put(key, Integer.toString(i));
            Bundle copy = WeatherDisplayLevelOS4.forWeather(args, original, endpoint);
            check(copy != original && ("v:1,c:" + (i+1) + ",g:" + (i+1)).equals(copy.getString("value")));
            check("unchanged".equals(copy.getString("other")));
            check("v:1,c:3,g:3".equals(original.getString("value")));
        }
        for (Object option : new Object[] {"2", "3", "-1", "unknown", true}) {
            prefs.put(key, option);
            check(WeatherDisplayLevelOS4.forWeather(args, original, endpoint) == null);
        }
        prefs.put(key, "2");
        original.putString("value", "v:1,c:2,g:1");
        check("v:1,c:3,g:3".equals(WeatherDisplayLevelOS4.forWeather(args, original, endpoint).getString("value")));
        for (String raw : new String[] {null, "", "v:2,c:3,g:3", "v:1,c:2,g:1;v:2,c:1,g:2"}) {
            original.putString("value", raw);
            check(WeatherDisplayLevelOS4.forWeather(args, original, endpoint) == null);
        }
        original.putString("value", "v:1,c:1,g:1");
        for (int index = 0; index < 4; index++) {
            Object[] bad = args.clone();
            bad[index] = "unrelated";
            check(WeatherDisplayLevelOS4.forWeather(bad, original, endpoint) == null);
        }
        source.uid++;
        check(WeatherDisplayLevelOS4.forWeather(args, original, endpoint) == null);
        source.uid--;
        source.name = "other";
        check(WeatherDisplayLevelOS4.forWeather(args, original, endpoint) == null);
        source.name = "com.miui.weather2";
        check(WeatherDisplayLevelOS4.forWeather(args, original, new WeatherNativeEndpointOS4((uid,pid) -> false)) == null);
        PackageInfo.version = 180000250L;
        check(WeatherDisplayLevelOS4.forWeather(args, original, endpoint) == null);
        PackageInfo.version = 180001050L;
        PackageInfo.uid++;
        check(WeatherDisplayLevelOS4.forWeather(args, original, endpoint) == null);
        PackageInfo.uid--;
        prefs.put("prefs_key_framework_api_allow_hook", false);
        check(WeatherDisplayLevelOS4.forWeather(args, original, endpoint) == null);
        prefs.put("prefs_key_framework_api_allow_hook", true);
        endpoint.retire();
        check(WeatherDisplayLevelOS4.forWeather(args, original, endpoint) == null);
        System.out.println("PASS: weather-only grade, preserved source, caller, version, authorization and retirement");
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError();
    }
}
