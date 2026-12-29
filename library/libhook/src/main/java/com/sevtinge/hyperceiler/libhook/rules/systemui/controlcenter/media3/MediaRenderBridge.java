// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3;

import android.os.Looper;
import android.widget.SeekBar;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.BiPredicate;

/** 只匹配通知中心公开的媒体接口，复用系统的拖动监听器。 */
final class MediaRenderBridge {
    private static final String BASE = "com.android.systemui.statusbar.notification.mediacontrol.";
    private static final String LISTENER =
        "com.android.systemui.media.controls.ui.viewmodel.SeekBarViewModel$SeekBarChangeListener";

    final Method attach;
    final Method detach;
    final Method render;
    private final Field holder;
    private final Field state;
    private final Field animating;
    private final Field source;
    private final Field listener;
    private final Field scrubbing;
    private final BiPredicate<Object, Object> sameInstance;
    private final Bars bars;

    interface Bars {
        /** 仅在绑定成功且系统监听器可用时创建进度条。 */
        SeekBar resolve(Object holder, boolean create);
    }

    static MediaRenderBridge probe(Class<?> controller, BiPredicate<Object, Object> sameInstance, Bars bars) {
        if (controller == null || bars == null || !controller.getName().equals(BASE + "MiuiMediaViewControllerImpl")) {
            return null;
        }
        try {
            return new MediaRenderBridge(controller, sameInstance, bars);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private MediaRenderBridge(Class<?> cls, BiPredicate<Object, Object> sameInstance, Bars bars)
            throws ReflectiveOperationException {
        this.sameInstance = sameInstance;
        this.bars = bars;
        holder = cls.getField("holder");
        state = cls.getField("seekBarRenderState");
        animating = cls.getField("panelAnimating");
        source = holder.getType().getField("seekBar");
        listener = source.getType().getField("mOnSeekBarChangeListener");
        scrubbing = state.getType().getField("scrubbing");
        attach = cls.getMethod("attach", holder.getType());
        detach = cls.getMethod("detach");
        render = cls.getMethod("onRenderState", state.getType());
        checkMembers();
    }

    private void checkMembers() throws ReflectiveOperationException {
        for (Field f : new Field[] {holder, state, animating, source, listener, scrubbing}) {
            if (Modifier.isStatic(f.getModifiers())) {
                throw new NoSuchFieldException(f.getName());
            }
        }
        for (Method m : new Method[] {attach, detach, render}) {
            if (Modifier.isStatic(m.getModifiers()) || m.getReturnType() != void.class) {
                throw new NoSuchMethodException(m.getName());
            }
        }
        if (!holder.getType().getName().equals(BASE + "MiuiMediaViewHolder")
                || !state.getType().getName().equals(BASE + "MiuiSeekBarRenderState")
                || !source.getType().getName().equals("miuix.miuixbasewidget.widget.HyperProgressSeekBar")
                || !SeekBar.class.isAssignableFrom(source.getType())
                || listener.getType() != SeekBar.OnSeekBarChangeListener.class
                || animating.getType() != boolean.class || scrubbing.getType() != boolean.class) {
            throw new NoSuchFieldException();
        }
    }

    /** 系统绑定成功后校验卡片归属，复用已初始化的监听器。 */
    SeekBar attached(Object owner, Object argument) {
        if (!main() || owner == null || argument == null) {
            return null;
        }
        try {
            if (!sameInstance.test(holder.get(owner), argument)) {
                return null;
            }
            SeekBar nativeBar = (SeekBar) source.get(argument);
            if (nativeBar == null) {
                return null;
            }
            Object callback = listener.get(nativeBar);
            if (!(callback instanceof SeekBar.OnSeekBarChangeListener)
                    || !LISTENER.equals(callback.getClass().getName())) {
                return null;
            }
            SeekBar custom = bars.resolve(argument, true);
            if (!replaced(nativeBar, custom)) {
                return null;
            }
            custom.setOnSeekBarChangeListener((SeekBar.OnSeekBarChangeListener) callback);
            custom.setVisibility(nativeBar.getVisibility());
            copy(nativeBar, custom, false);
            return custom;
        } catch (IllegalAccessException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    /** 系统应用播放状态后才提交渲染状态，忽略动画中的过期回调。 */
    void rendered(Object owner, Object argument) {
        if (!main() || owner == null || argument == null) {
            return;
        }
        try {
            if (animating.getBoolean(owner) || !sameInstance.test(state.get(owner), argument)) {
                return;
            }
            Object current = holder.get(owner);
            if (current == null) {
                return;
            }
            SeekBar nativeBar = (SeekBar) source.get(current);
            SeekBar custom = bars.resolve(current, false);
            if (!replaced(nativeBar, custom)) {
                return;
            }
            copy(nativeBar, custom, scrubbing.getBoolean(argument));
        } catch (IllegalAccessException | RuntimeException | LinkageError ignored) {
            // 宿主切换或已释放时，跳过本次回调。
        }
    }

    /** 在系统清空卡片前移除监听器，解绑过程不创建控件。 */
    void detaching(Object owner) {
        if (!main() || owner == null) {
            return;
        }
        try {
            Object current = holder.get(owner);
            if (current == null) {
                return;
            }
            SeekBar custom = bars.resolve(current, false);
            if (custom != null && custom != source.get(current)) {
                custom.setOnSeekBarChangeListener(null);
            }
        } catch (IllegalAccessException | RuntimeException | LinkageError ignored) {
            // 宿主切换或已释放时，跳过本次回调。
        }
    }

    private static boolean main() {
        return Looper.myLooper() == Looper.getMainLooper();
    }

    private static boolean replaced(SeekBar original, SeekBar custom) {
        return original != null && custom != null && original != custom && original.getParent() == null
            && custom.getParent() != null;
    }

    private static void copy(SeekBar from, SeekBar to, boolean scrubbing) {
        if (to.isEnabled() != from.isEnabled()) {
            to.setEnabled(from.isEnabled());
        }
        if (from.isEnabled() && (scrubbing || to.isPressed())) {
            return;
        }
        if (to.getMax() != from.getMax()) {
            to.setMax(from.getMax());
        }
        if (to.getProgress() != from.getProgress()) {
            to.setProgress(from.getProgress());
        }
    }
}
