/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.libhook.rules.home.dock;

import android.content.ContentResolver;
import com.sevtinge.hyperceiler.libhook.provider.HomeLayoutPrefsSnapshot;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Drive the real observer and provider worker, including writes during a cursor read. */
public final class LayoutPublicationTest {
    private static final String URI = "content://com.sevtinge.hyperceiler.provider.sharedprefs/pref/";
    private static final String ICON = "prefs_key_home_layout_icon_scale";
    private static final String WIDGET = "prefs_key_home_layout_widget_scale";

    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }

    private static void await(BooleanSupplier condition, String message) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (!condition.getAsBoolean()) {
            check(System.nanoTime() < deadline, message);
            Thread.sleep(10);
        }
    }

    private static boolean widget(int scale) {
        var snapshot = HomeLayoutNativeEndpointOS4.readPreferences();
        return snapshot.tweaks()[9] == 0 && snapshot.objectScales()[4] == 1
            && snapshot.objectScales()[5] == scale;
    }

    public static void main(String[] args) throws Exception {
        ContentResolver.setSpecs(HomeLayoutPrefsSnapshot.specs());
        ContentResolver.setRows(Map.of(ICON + "_enable", 1, ICON, 120));
        HomeLayoutNativeEndpointOS4.startCombinedPrefetch();
        await(() -> HomeLayoutNativeEndpointOS4.readPreferences().tweaks()[9] == 1, "no icon baseline");
        check(HomeLayoutNativeEndpointOS4.readReadyPreferences().tweaks()[8] == 0x73, "icon baseline");
        CountDownLatch reading = new CountDownLatch(1), release = new CountDownLatch(1);
        ContentResolver.afterRead = key -> {
            if (!ICON.equals(key)) return;
            reading.countDown();
            try {
                check(release.await(4, TimeUnit.SECONDS), "cursor barrier timed out");
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
        };
        ContentResolver.putRow(ICON + "_enable", 0);
        ContentResolver.signalChange(URI + "boolean/" + ICON + "_enable");
        try {
            check(reading.await(4, TimeUnit.SECONDS), "change did not reach observer");
            check(HomeLayoutNativeEndpointOS4.readReadyPreferences() == null, "stale icon served as live");
            check(HomeLayoutNativeEndpointOS4.readPreferences().tweaks()[9] == 1, "lost last good");
            ContentResolver.putRow(WIDGET + "_enable", 1);
            ContentResolver.putRow(WIDGET, 70);
            for (int n = 0; n < 20; n++) ContentResolver.signalChange(URI + "integer/" + WIDGET);
        } finally {
            release.countDown();
        }
        await(() -> widget(70), "newest write was dropped");
        check(HomeLayoutNativeEndpointOS4.readReadyPreferences().objectScales()[5] == 70, "wrong widget");
        check(ContentResolver.queryCount() == 3, "did not coalesce changes");

        // No launch request to wake the worker here. A single transient provider
        // death after the write must not strand the previous revision indefinitely.
        var failOnce = new AtomicBoolean(true);
        ContentResolver.afterRead = key -> {
            if (failOnce.getAndSet(false)) throw new IllegalStateException("provider exited");
        };
        ContentResolver.putRow(WIDGET, 90);
        ContentResolver.signalChange(URI + "integer/" + WIDGET);
        await(() -> widget(90), "missing one-shot recovery");
        check(ContentResolver.queryCount() == 5, "unexpected recovery count");
        ContentResolver.wrongSchema(true);
        ContentResolver.signalChange(URI + "boolean/" + WIDGET + "_enable");
        await(() -> ContentResolver.queryCount() >= 7, "no retry on bad schema");
        Thread.sleep(400);
        check(ContentResolver.queryCount() == 7, "persistent failure caused idle polling");
        check(HomeLayoutNativeEndpointOS4.readReadyPreferences() == null && widget(90),
            "bad schema became current or erased last good");
        ContentResolver.setRows(Map.of());
        ContentResolver.signalChange(URI + "boolean/" + WIDGET + "_enable");
        await(() -> HomeLayoutNativeEndpointOS4.readPreferences().objectScales()[4] == 0, "reset");
        var reset = HomeLayoutNativeEndpointOS4.readReadyPreferences();
        check(reset != null && reset.tweaks()[9] == 0 && reset.iconScalePercent() == 0
            && reset.objectScales()[4] == 0, "empty reset rejected");
        // All three percentages share the same legacy byte. A percentage-only
        // change must still reach the next published layout.
        ContentResolver.putRow(ICON + "_enable", 1);
        for (int percent : new int[]{99, 100, 103, 99}) {
            ContentResolver.putRow(ICON, percent);
            ContentResolver.signalChange(URI + "integer/" + ICON);
            await(() -> {
                var live = HomeLayoutNativeEndpointOS4.readReadyPreferences();
                return live != null && live.iconScalePercent() == percent && live.tweaks()[8] == 0x70;
            }, "lost same-code icon update " + percent);
        }
        ContentResolver.putRow(ICON + "_enable", 0);
        ContentResolver.signalChange(URI + "boolean/" + ICON + "_enable");
        await(() -> {
            var live = HomeLayoutNativeEndpointOS4.readReadyPreferences();
            return live != null && live.iconScalePercent() == 0 && live.tweaks()[9] == 0;
        }, "disabled icon percentage retained");
        System.out.println("PASS same-code icon percentage changes and disable");
        check(HomeLayoutNativeEndpointOS4.pauseForHotReload(), "worker remained alive");
        check(HomeLayoutNativeEndpointOS4.readReadyPreferences() == null, "retired revision served");
        System.out.println("PASS pending revision, in-flight writes, bounded recovery, schema fault, reset and retirement");
    }
}
