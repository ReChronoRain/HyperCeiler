/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.libhook.rules.home.dock;

import android.net.Uri;
import android.os.Parcel;
import com.sevtinge.hyperceiler.libhook.provider.HomeLayoutPrefsSnapshot;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

public final class MediumFolderRefreshTest {
    private static final String BASE = "content://com.sevtinge.hyperceiler.provider.sharedprefs/pref/";
    private static final String H = "home_layout_medium_folder_horizontal_scale";
    private static final String V = "home_layout_medium_folder_vertical_scale";

    private static boolean matches(String suffix) throws Exception {
        var method = HomeLayoutNativeEndpointOS4.class.getDeclaredMethod("isLayoutChange", Uri.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, Uri.parse(BASE + suffix));
    }

    private static void checkScale(Map<String, ?> prefs, int... expected) {
        try (var cursor = HomeLayoutPrefsSnapshot.cursorValues(prefs)) {
            var snapshot = HomeLayoutNativeEndpointOS4.readLocalSnapshot(null, cursor);
            if (snapshot == null || !Arrays.equals(snapshot.layout().objectScales(), expected))
                throw new AssertionError("Unexpected folder scales after provider round trip");
        }
    }

    private static void checkWorkspace() throws Exception {
        String[] axes = {"top", "bottom", "horizontal"};
        int[] neutral = {30, 120, 20};
        int[] delta = {12, 18, 8};
        for (String axis : axes) for (String prefix : new String[]{"", "prefs_key_"}) {
            String key = prefix + "home_layout_workspace_padding_" + axis;
            if (!matches("integer/" + key) || !matches("boolean/" + key + "_enable"))
                throw new AssertionError("Missed workspace change " + key);
        }
        // Keep an independent icon-scale request on. It must not activate
        // layout controls or turn a disabled saved margin into an inset.
        for (int mask = 0; mask < 8; ++mask) for (int mode = 0; mode < 3; ++mode) {
            var prefs = new HashMap<String, Object>();
            prefs.put("prefs_key_home_layout_icon_scale_enable", true);
            int[] enabled = new int[8], deltas = new int[8];
            for (int i = 0; i < axes.length; ++i) {
                String key = "prefs_key_home_layout_workspace_padding_" + axes[i];
                boolean on = (mask & (1 << i)) != 0;
                prefs.put(key + "_enable", on);
                if (mode != 0) prefs.put(key, mode == 1 ? neutral[i] + delta[i] : 999);
                enabled[2 + i] = on ? 1 : 0;
                deltas[2 + i] = on && mode == 1 ? delta[i] : 0;
            }
            try (var cursor = HomeLayoutPrefsSnapshot.cursorValues(prefs)) {
                var snapshot = HomeLayoutNativeEndpointOS4.readLocalSnapshot(null, cursor);
                if (snapshot == null || !Arrays.equals(snapshot.layout().knobEnabled(), enabled)
                    || !Arrays.equals(snapshot.layout().knobDeltaDp(), deltas))
                    throw new AssertionError("Unexpected workspace request mask=" + mask + " mode=" + mode);
            }
        }
        System.out.println("PASS 12 workspace observer routes, 24 default, adjusted and invalid workspace snapshots");
    }

    private static void checkCompanionRoutes() {
        int[] enabled = {1, 1, 1, 1, 1, 1, 1, 1};
        int[] tweaks = {3, 0, 8, 5, 0, 8, 5, 0, 0x6a, 1, 1, 0, 1, 110, 1, 120, 1};
        if (tweaks.length != HomeLayoutNativeEndpointOS4.TWEAK_COUNT) throw new AssertionError();
        for (int version = 1; version <= 4; ++version) for (int bottom : new int[]{0, 40}) {
            int[] deltas = {bottom, 4, 12, 18, 8, 2, 1, 1};
            var layout = new HomeLayoutNativeEndpointOS4.Snapshot(
                HomeLayoutNativeEndpointOS4.ACK, 0, 4, 6, enabled, deltas, tweaks);
            var value = new HomeLayoutNativeEndpointOS4.CombinedSnapshot(1, 1, 21L, 45L, 71L, layout);
            var reply = Parcel.obtain();
            try {
                HomeLayoutNativeEndpointOS4.writeCombinedReply(reply, value,
                    version == 2, version == 3, version == 4);
                reply.setDataPosition(0);
                if (reply.dataSize() != (version == 1 ? 188 : 196)
                    || reply.readInt() != 0x48435330 + version || reply.readInt() != 1 || reply.readInt() != 1
                    || reply.readLong() != 21L || reply.readLong() != 45L || reply.readLong() != 71L
                    || reply.readInt() != 0 || reply.readInt() != 4 || reply.readInt() != 6 || reply.readInt() != 8)
                    throw new AssertionError("Changed HCS" + version + " header or size");
                for (int i = 0; i < enabled.length; i++) {
                    boolean forwarded = i == 1 || i >= 5;
                    if (reply.readInt() != (forwarded ? 1 : 0) || reply.readInt() != (forwarded ? deltas[i] : 0))
                        throw new AssertionError("Unexpected companion control " + i);
                }
                if (reply.readInt() != tweaks.length) throw new AssertionError("Missing tweak count");
                for (int i = 0; i < tweaks.length; ++i) {
                    if (reply.readInt() != (i == 9 ? 0 : tweaks[i]))
                        throw new AssertionError("Unexpected companion tweak " + i);
                }
                if (reply.dataAvail() != (version == 1 ? 0 : 8)
                    || !Arrays.equals(value.layout().tweaks(), tweaks) || tweaks[9] != 1
                    || !Arrays.equals(value.layout().knobEnabled(), enabled)
                    || !Arrays.equals(value.layout().knobDeltaDp(), deltas))
                    throw new AssertionError("Changed trailer or local snapshot");
            } finally {
                reply.recycle();
            }
        }
        System.out.println("PASS HCS1..4 icon isolation and enabled zero-delta dock routing");
    }

    private static void checkIconScale() {
        int[][] expected = {{-1, 0x70}, {60, 0x63}, {70, 0x66}, {80, 0x6a},
            {100, 0x70}, {120, 0x73}, {140, 0x76}};
        for (boolean on : new boolean[]{false, true}) for (int[] row : expected) {
            var prefs = new HashMap<String, Object>();
            prefs.put("prefs_key_home_layout_icon_scale_enable", on);
            if (row[0] >= 0) prefs.put("prefs_key_home_layout_icon_scale", row[0]);
            try (var cursor = HomeLayoutPrefsSnapshot.cursorValues(prefs)) {
                var layout = HomeLayoutNativeEndpointOS4.readLocalSnapshot(null, cursor).layout();
                if (layout.tweaks()[8] != row[1] || layout.tweaks()[9] != (on ? 1 : 0))
                    throw new AssertionError("Icon scale lost in full layout for " + row[0]);
            }
        }
        System.out.println("PASS 14 full layout icon scales including absent and explicit legacy levels");
    }

    private static void checkPreciseIconWire() {
        for (boolean on : new boolean[]{false, true}) for (int pct = 58; pct <= 141; pct++) {
            var prefs = new HashMap<String, Object>();
            prefs.put("prefs_key_home_layout_icon_scale_enable", on);
            // Exercise the absent, out-of-range, disabled and all 81 selectable values.
            if (pct != 58) prefs.put("prefs_key_home_layout_icon_scale", pct);
            int expected = on && pct >= 60 && pct <= 140 ? pct : 0;
            var reply = Parcel.obtain();
            try (var cursor = HomeLayoutPrefsSnapshot.cursorValues(prefs)) {
                var snapshot = HomeLayoutNativeEndpointOS4.readLocalSnapshot(null, cursor);
                var layout = snapshot.layout();
                int legacy = pct < 60 || pct > 140 ? 0x70 : pct < 100
                    ? 0x50 + Math.round(pct * 32 / 100f) : 0x60 + Math.round(pct * 16 / 100f);
                if (layout.tweaks()[8] != legacy || layout.tweaks()[9] != (on ? 1 : 0)
                    || layout.iconScalePercent() != expected)
                    throw new AssertionError("Icon representations disagree at " + pct);
                HomeLayoutWire.write(reply, layout, snapshot.gestures(), 123);
                reply.setDataPosition(0);
                while (reply.dataAvail() > 0 && reply.readInt() != HomeLayoutNativeEndpointOS4.ENDPOINT_DIAGNOSTICS_MAGIC) {}
                if (reply.readInt() != 1 || reply.readInt() != HomeLayoutNativeEndpointOS4.ENDPOINT_REVISION
                    || (reply.readInt() & 4095) != 4095 || reply.readInt() != 123)
                    throw new AssertionError("Missing icon percentage capability");
                reply.setDataPosition(reply.dataSize() - 16);
                if (reply.readInt() != 0x48435443 || reply.readInt() != 0
                    || reply.readInt() != 0x48434950 || reply.readInt() != expected)
                    throw new AssertionError("Unexpected HCL4 trailer at " + pct);
            } finally {
                reply.recycle();
            }
        }
        System.out.println("PASS 168 HCL4 snapshots with exact icon percentages and legacy fallback");
    }

    private static void checkTitleFrames() {
        var changing = new java.util.AbstractSet<String>() {
            @Override public int size() { return 1024; }
            @Override public java.util.Iterator<String> iterator() {
                return java.util.stream.IntStream.range(0, 1025).mapToObj(i -> "org.p" + i + "฿x฿z").iterator();
            }
        };
        String key = "prefs_key_home_title_title_icontitlecustomization";
        try (var cursor = HomeLayoutPrefsSnapshot.cursorValues(Map.of(key, changing, key + "_onoff", true))) {
            var snapshot = HomeLayoutNativeEndpointOS4.readLocalSnapshot(null, cursor);
            if (snapshot == null || snapshot.layout().customTitles().length != 0)
                throw new AssertionError("Missed post-copy size check");
        }
        String repeated = "03:1:b01:a1:b";
        HomeLayoutPrefsSnapshot.validateTitleRecords(repeated);
        if (!Arrays.equals(HomeLayoutPrefsSnapshot.decodeTitleRecords(repeated).toArray(),
                new String[]{"b", "a"})) throw new AssertionError("Changed record order or deduplication");
        var records = new java.util.HashSet<String>();
        for (int i = 0; i < 128; ++i)
            records.add((char) ('A' + i) + "x".repeat(i == 0 ? 1014 : 1018));
        String limit = HomeLayoutPrefsSnapshot.encodeTitleRecords(records);
        if (limit.length() != 131072 || !HomeLayoutPrefsSnapshot.decodeTitleRecords(limit).equals(records))
            throw new AssertionError("Title frame at the limit");
        HomeLayoutPrefsSnapshot.validateTitleRecords(limit);
        records.remove("A" + "x".repeat(1014));
        records.add("A" + "x".repeat(1015));
        try {
            HomeLayoutPrefsSnapshot.encodeTitleRecords(records);
            throw new AssertionError("Oversized frame");
        } catch (IllegalArgumentException expected) { }
        for (String bad : new String[]{null, "", "1:", "1:1:", "1:x:a", "1025:", "1:1025:", "0:x", limit + "x"}) {
            try {
                HomeLayoutPrefsSnapshot.validateTitleRecords(bad);
                throw new AssertionError("Invalid frame passed validation");
            } catch (IllegalArgumentException expected) { }
            try {
                HomeLayoutPrefsSnapshot.decodeTitleRecords(bad);
                throw new AssertionError("Invalid frame decoded");
            } catch (IllegalArgumentException expected) { }
        }
        System.out.println("PASS title frame validation, limits, encounter order and duplicates");
    }

    private static void checkStoredTitles() {
        String key = "prefs_key_home_title_title_icontitlecustomization";
        String title = "文".repeat(510) + "🏠";
        String valid = "org.example฿" + title + "฿abcde";
        String oversized = "org.long฿" + "X".repeat(1024) + "฿abcde";
        var many = new java.util.HashSet<String>();
        for (int i = 0; i < 1025; ++i) many.add("org.p" + i + "฿title฿abcde");
        var large = new java.util.HashSet<String>();
        for (int i = 0; i < 260; ++i) large.add("org.p" + i + "฿" + title + "฿abcde");
        var mixed = java.util.Set.of(valid, oversized);
        for (var records : java.util.List.of(mixed, many, large)) {
            try {
                HomeLayoutPrefsSnapshot.encodeTitleRecords(records);
                throw new AssertionError("Oversized packet accepted by strict encoder");
            } catch (IllegalArgumentException expected) { }
            for (boolean enabled : new boolean[]{false, true}) {
                var prefs = Map.of(key, records, key + "_onoff", enabled,
                    "prefs_key_home_layout_icon_scale_enable", true, "prefs_key_home_layout_icon_scale", 103);
                try (var cursor = HomeLayoutPrefsSnapshot.cursorValues(prefs)) {
                    var read = HomeLayoutNativeEndpointOS4.readLocalSnapshot(null, cursor);
                    if (read == null || read.layout().iconScalePercent() != 103)
                        throw new AssertionError("Stored title disabled unrelated settings");
                    var names = read.layout().customTitles();
                    if (enabled && records == mixed) {
                        if (!Arrays.deepEquals(names, new String[][]{{"org.example", title}}))
                            throw new AssertionError("Valid sibling lost");
                    } else if (names.length != 0) throw new AssertionError("Unexpected title override");
                }
            }
        }
        try (var cursor = HomeLayoutPrefsSnapshot.cursorValues(Map.of(key, java.util.Set.of(3)))) {
            if (cursor != null) throw new AssertionError("Wrong title record type accepted");
        }
        System.out.println("PASS title limits, valid sibling, disabled, strict encoder and malformed types");
    }

    private static void checkSnapshotIsolation() {
        var specs = HomeLayoutPrefsSnapshot.specs();
        for (int target = 0; target < specs.length; ++target) {
            String[] field = specs[target];
            Object value = switch (field[0]) {
                case "boolean" -> true;
                case "integer" -> 17;
                case "string" -> "23";
                case "stringset" -> java.util.Set.of("demo.one฿x฿a");
                case "text" -> "test";
                case "long" -> 7L;
                default -> throw new AssertionError("Unknown type " + field[0]);
            };
            String key = "prefs_key_" + field[1];
            try (var cursor = HomeLayoutPrefsSnapshot.cursorValues(Map.of(key, value))) {
                if (cursor == null || !cursor.moveToFirst() || cursor.getColumnCount() != specs.length + 1
                        || !"schema".equals(cursor.getColumnName(0)) || cursor.getInt(0) != HomeLayoutPrefsSnapshot.SCHEMA)
                    throw new AssertionError("Schema changed");
                for (int i = 0; i < specs.length; ++i) {
                    if (!specs[i][1].equals(cursor.getColumnName(i + 1)) || cursor.isNull(i + 1) == (i == target))
                        throw new AssertionError("Unexpected field " + i + " for " + key);
                }
            }
            try (var cursor = HomeLayoutPrefsSnapshot.cursorValues(Map.of(key, new Object()))) {
                if (cursor != null) throw new AssertionError("Accepted malformed field " + key);
            }
        }
        String packet = HomeLayoutPrefsSnapshot.encodeTitleRecords(java.util.Set.of(
            "demo.one฿B฿a", "demo.one฿A฿b", "demo.two_3฿名฿字฿a",
            "demo..bad฿x฿a", "demo.bad-1฿x฿a", "nodot฿x฿a", "demo.empty฿฿a"));
        String[][] expected = {{"demo.one", "A"}, {"demo.two_3", "名฿字"}};
        String[][] first = HomeLayoutPrefsSnapshot.customTitles(packet);
        if (!Arrays.deepEquals(first, expected)) throw new AssertionError("Title selection");
        first[0][0] = "changed";
        if (!Arrays.deepEquals(HomeLayoutPrefsSnapshot.customTitles(packet), expected))
            throw new AssertionError("Shared title state");
    }

    private static void checkGridPreferences() {
        String prefix = "prefs_key_home_layout_unlock_grids_";
        for (boolean enabled : new boolean[]{false, true}) {
            for (int x : new int[]{Integer.MIN_VALUE, 2, 3, 4, 9, 10, Integer.MAX_VALUE}) {
                for (int y : new int[]{Integer.MIN_VALUE, 3, 4, 6, 13, 14, Integer.MAX_VALUE}) {
                    var prefs = Map.of(prefix + "new", enabled, prefix + "cell_x", x, prefix + "cell_y", y,
                        "prefs_key_home_layout_icon_scale_enable", true, "prefs_key_home_layout_icon_scale", 103);
                    try (var cursor = HomeLayoutPrefsSnapshot.cursorValues(prefs)) {
                        var snapshot = HomeLayoutNativeEndpointOS4.readLocalSnapshot(null, cursor);
                        if (snapshot == null) throw new AssertionError("Grid discarded unrelated controls");
                        var layout = snapshot.layout();
                        boolean valid = x >= 3 && x <= 9 && y >= 4 && y <= 13;
                        if (layout.gridEnabled() != (valid && enabled ? 1 : 0)
                            || layout.cellX() != (valid ? x : 4) || layout.cellY() != (valid ? y : 6)
                            || layout.iconScalePercent() != 103)
                            throw new AssertionError("Unexpected grid " + enabled + " " + x + "x" + y);
                    }
                }
            }
        }
        try (var malformed = HomeLayoutPrefsSnapshot.cursorValues(Map.of(prefix + "cell_x", "4"))) {
            if (malformed != null) throw new AssertionError("Incorrect grid type accepted");
        }
        System.out.println("PASS 98 grid boundaries and stale grid pairs, malformed type rejected");
    }

    public static void main(String[] args) throws Exception {
        checkTitleFrames();
        checkStoredTitles();
        checkSnapshotIsolation();
        checkGridPreferences();
        checkCompanionRoutes();
        checkIconScale();
        checkPreciseIconWire();
        checkWorkspace();
        String dock = HomeLayoutPrefsSnapshot.DOCK_HORIZONTAL_KEY;
        String workspace = "home_layout_workspace_padding_horizontal";
        for (String prefix : new String[]{"", "prefs_key_"}) {
            if (!matches("integer/" + prefix + dock) || !matches("boolean/" + prefix + dock + "_enable"))
                throw new AssertionError("Missed Dock change");
        }
        for (int margin : new int[]{0, 20, 28, 100}) for (boolean enabled : new boolean[]{false,true}) {
            try (var cursor = HomeLayoutPrefsSnapshot.cursorValues(Map.of(
                    "prefs_key_" + dock + "_enable", enabled, "prefs_key_" + dock, margin,
                    "prefs_key_" + workspace + "_enable", true, "prefs_key_" + workspace, 31))) {
                var snapshot = HomeLayoutNativeEndpointOS4.readLocalSnapshot(null, cursor);
                if (snapshot == null || snapshot.layout().dockHorizontalDelta() != (enabled ? margin - 20 : 0)
                        || snapshot.layout().knobDeltaDp()[4] != 11)
                    throw new AssertionError("Dock and workspace margins must remain independent");
            }
        }
        System.out.println("PASS 4 Dock observer routes, 8 independent Dock and workspace snapshots");
        for (String key : new String[]{H, V}) {
            for (String prefix : new String[]{"", "prefs_key_"}) {
                if (!matches("integer/" + prefix + key)
                    || !matches("boolean/" + prefix + key + "_enable"))
                    throw new AssertionError("Missed change to " + prefix + key);
            }
            if (matches("integer/prefs_key_" + key + "_other"))
                throw new AssertionError("Invalidated on unrelated key");
        }
        if (!matches("boolean/prefs_key_home_layout_icon_scale_enable"))
            throw new AssertionError("Legacy invalidation lost");
        checkScale(Map.of("prefs_key_" + H + "_enable", true, "prefs_key_" + H, 125,
            "prefs_key_" + V + "_enable", true, "prefs_key_" + V, 85),
            0,100,0,100,0,100,1,125,1,85);
        checkScale(Map.of("prefs_key_" + H, 125, "prefs_key_" + V + "_enable", true),
            0,100,0,100,0,100,0,125,1,100);
        checkScale(Map.of(), 0,100,0,100,0,100,0,100,0,100);
        System.out.println("PASS 8 observer routes, 2 exclusions, legacy key, 3 provider snapshots");
    }
}
