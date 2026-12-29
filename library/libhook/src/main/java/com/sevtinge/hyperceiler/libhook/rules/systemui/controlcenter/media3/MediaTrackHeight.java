// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3;

import android.os.Looper;
import android.widget.SeekBar;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** SystemUI can inline the holder constructor. Bind only each controller's own attached bar. */
final class MediaTrackHeight {
    private static final String BASE = "com.android.systemui.statusbar.notification.mediacontrol.";
    private static final String ISLAND = "com.android.systemui.statusbar.notification.mediaisland.";
    private final boolean island;
    final Method attach;
    private final Field holder, source, minimum, current, maximum;

    static MediaTrackHeight probe(Class<?> controller) {
        if (controller == null || !controller.getName().equals(BASE + "MiuiMediaViewControllerImpl")) return null;
        try {
            return new MediaTrackHeight(controller, false, "holder");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            return null;
        }
    }

    static MediaTrackHeight[] probeIsland(Class<?> controller) {
        if (controller == null || !controller.getName().equals(ISLAND + "MiuiIslandMediaViewBinderImpl")) return null;
        try {
            MediaTrackHeight live = new MediaTrackHeight(controller, true, "holder");
            MediaTrackHeight dummy = new MediaTrackHeight(controller, true, "dummyHolder");
            return live.attach.equals(dummy.attach) ? new MediaTrackHeight[]{live, dummy} : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            return null;
        }
    }

    private MediaTrackHeight(Class<?> controller, boolean island, String field) throws ReflectiveOperationException {
        this.island = island;
        holder = controller.getField(field);
        Class<?> viewHolder = holder.getType();
        source = viewHolder.getField("seekBar");
        Class<?> bar = source.getType();
        attach = island ? controller.getMethod("attach", viewHolder, viewHolder)
                        : controller.getMethod("attach", viewHolder);
        String expected = island ? ISLAND + "MiuiIslandMediaViewHolder" : BASE + "MiuiMediaViewHolder";
        if (!viewHolder.getName().equals(expected)
                || !bar.getName().equals("miuix.miuixbasewidget.widget.HyperProgressSeekBar")
                || !SeekBar.class.isAssignableFrom(bar) || attach.getReturnType() != void.class
                || Modifier.isStatic(attach.getModifiers()) || Modifier.isStatic(holder.getModifiers())
                || Modifier.isStatic(source.getModifiers())) throw new NoSuchFieldException();
        minimum = dimension(bar, "mProgressSeekBarMinHeight");
        maximum = dimension(bar, "mProgressSeekBarMaxHeight");
        current = dimension(bar, "mProgressHeight");
    }

    private static Field dimension(Class<?> bar, String name) throws ReflectiveOperationException {
        Field field = bar.getDeclaredField(name);
        if (field.getType() != int.class || Modifier.isStatic(field.getModifiers())) throw new NoSuchFieldException(name);
        field.setAccessible(true);
        return field;
    }

    // Notification settings store tenths of dp. MIUI centers its track on even pixel boundaries.
    static int pixels(int stored, float density) {
        int tenths = stored >= 20 && stored <= 110 ? stored : 80;
        return Math.max(2, Math.round(tenths / 10f * density) & ~1);
    }

    // The island slider stores whole dp and allows 2..14, unlike the notification slider.
    static int islandPixels(int stored, float density) {
        int dp = stored >= 2 && stored <= 14 ? stored : 6;
        return Math.max(2, Math.round(dp * density) & ~1);
    }

    boolean apply(Object owner, Object argument, int value) {
        if (owner == null || argument == null || Looper.myLooper() != Looper.getMainLooper()) return false;
        try {
            if (holder.get(owner) != argument) return false;
            SeekBar bar = (SeekBar) source.get(argument);
            if (bar == null || bar.isPressed()) return false;
            int oldMin = minimum.getInt(bar), oldMax = maximum.getInt(bar), oldHeight = current.getInt(bar);
            if (oldMin <= 0 || oldMax < oldMin || oldHeight != oldMin) return false;
            float density = bar.getResources().getDisplayMetrics().density;
            int target = island ? islandPixels(value, density) : pixels(value, density);
            // drawPrimaryMode reads getMaxHeight(), while drawHighEndMode reads mProgressHeight.
            // The widget's own constructor initializes both inherited bounds to its resting height.
            int low = bar.getMinHeight(), high = bar.getMaxHeight();
            if (target == oldMin && low == target && high == target) return true;
            try {
                if (target > oldMax) maximum.setInt(bar, target);
                minimum.setInt(bar, target);
                current.setInt(bar, target);
                bar.setMinHeight(target);
                bar.setMaxHeight(target);
                bar.invalidate();
                return true;
            } catch (IllegalAccessException | RuntimeException error) {
                if (current.getInt(bar) != oldHeight) current.setInt(bar, oldHeight);
                if (minimum.getInt(bar) != oldMin) minimum.setInt(bar, oldMin);
                if (maximum.getInt(bar) != oldMax) maximum.setInt(bar, oldMax);
                if (bar.getMinHeight() != low) bar.setMinHeight(low);
                if (bar.getMaxHeight() != high) bar.setMaxHeight(high);
                return false;
            }
        } catch (IllegalAccessException | RuntimeException | LinkageError unsupported) {
            return false;
        }
    }
}
