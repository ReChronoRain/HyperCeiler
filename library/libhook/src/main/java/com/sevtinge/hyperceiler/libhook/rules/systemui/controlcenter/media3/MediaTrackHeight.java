// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3;

import android.os.Looper;
import android.widget.SeekBar;
import io.github.lingqiqi5211.ezhooktool.core.java.Fields;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.BiPredicate;

/** 仅调整当前通知中心卡片持有的原生进度条。 */
final class MediaTrackHeight {
    private static final String BASE = "com.android.systemui.statusbar.notification.mediacontrol.";
    final Method attach;
    private final Field holder;
    private final Field source;
    private final Field minimum;
    private final Field current;
    private final Field maximum;
    private final BiPredicate<Object, Object> sameInstance;

    static MediaTrackHeight probe(Class<?> controller, BiPredicate<Object, Object> sameInstance) {
        if (controller == null || !controller.getName().equals(BASE + "MiuiMediaViewControllerImpl")) {
            return null;
        }
        try {
            return new MediaTrackHeight(controller, sameInstance);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            return null;
        }
    }

    private MediaTrackHeight(Class<?> controller, BiPredicate<Object, Object> sameInstance)
            throws ReflectiveOperationException {
        this.sameInstance = sameInstance;
        holder = controller.getField("holder");
        Class<?> viewHolder = holder.getType();
        source = viewHolder.getField("seekBar");
        Class<?> bar = source.getType();
        attach = controller.getMethod("attach", viewHolder);
        if (!viewHolder.getName().equals(BASE + "MiuiMediaViewHolder")
                || !bar.getName().equals("miuix.miuixbasewidget.widget.HyperProgressSeekBar")
                || !SeekBar.class.isAssignableFrom(bar) || attach.getReturnType() != void.class
                || Modifier.isStatic(attach.getModifiers()) || Modifier.isStatic(holder.getModifiers())
                || Modifier.isStatic(source.getModifiers())) {
            throw new NoSuchFieldException();
        }
        minimum = dimension(bar, "mProgressSeekBarMinHeight");
        maximum = dimension(bar, "mProgressSeekBarMaxHeight");
        current = dimension(bar, "mProgressHeight");
    }

    private static Field dimension(Class<?> bar, String name) throws ReflectiveOperationException {
        // 使用项目统一的字段查找接口，仍限定为控件自身声明的实例字段。
        Field field = Fields.find(bar).filterByName(name).first();
        if (!bar.equals(field.getDeclaringClass()) || field.getType() != int.class || Modifier.isStatic(field.getModifiers())) {
            throw new NoSuchFieldException(name);
        }
        return field;
    }

    // 设置按十分之一 dp 存储，原生轨道按偶数像素居中绘制。
    static int pixels(int stored, float density) {
        int tenths = stored >= 20 && stored <= 110 ? stored : 80;
        return Math.max(2, Math.round(tenths / 10f * density) & ~1);
    }

    boolean apply(Object owner, Object argument, int value) {
        if (owner == null || argument == null || Looper.myLooper() != Looper.getMainLooper()) {
            return false;
        }
        try {
            if (!sameInstance.test(holder.get(owner), argument)) {
                return false;
            }
            SeekBar bar = (SeekBar) source.get(argument);
            if (bar == null || bar.isPressed()) {
                return false;
            }
            return resize(bar, value);
        } catch (IllegalAccessException | RuntimeException | LinkageError unsupported) {
            return false;
        }
    }

    private boolean resize(SeekBar bar, int value) throws IllegalAccessException {
        int oldMin = minimum.getInt(bar);
        int oldMax = maximum.getInt(bar);
        int oldHeight = current.getInt(bar);
        if (oldMin <= 0 || oldMax < oldMin || oldHeight != oldMin) {
            return false;
        }
        int target = pixels(value, bar.getResources().getDisplayMetrics().density);
        // 两种绘制模式分别读取父类最大高度和控件当前高度，需同步更新。
        int low = bar.getMinHeight();
        int high = bar.getMaxHeight();
        if (target == oldMin && low == target && high == target) {
            return true;
        }
        try {
            if (target > oldMax) {
                maximum.setInt(bar, target);
            }
            minimum.setInt(bar, target);
            current.setInt(bar, target);
            bar.setMinHeight(target);
            bar.setMaxHeight(target);
            bar.invalidate();
            return true;
        } catch (IllegalAccessException | RuntimeException error) {
            restore(bar, oldMin, oldMax, oldHeight, low, high);
            return false;
        }
    }

    private void restore(SeekBar bar, int oldMin, int oldMax, int oldHeight, int low, int high)
            throws IllegalAccessException {
        if (current.getInt(bar) != oldHeight) {
            current.setInt(bar, oldHeight);
        }
        if (minimum.getInt(bar) != oldMin) {
            minimum.setInt(bar, oldMin);
        }
        if (maximum.getInt(bar) != oldMax) {
            maximum.setInt(bar, oldMax);
        }
        if (bar.getMinHeight() != low) {
            bar.setMinHeight(low);
        }
        if (bar.getMaxHeight() != high) {
            bar.setMaxHeight(high);
        }
    }
}
