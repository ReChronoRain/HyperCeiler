/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.libhook.rules.camera;

import android.app.Application;
import android.graphics.Rect;
import android.util.Log;
import android.view.View;
import android.view.ViewParent;
import android.widget.TextView;

import com.sevtinge.hyperceiler.libhook.BuildConfig;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** Check the rendered control's own state in debug builds. Never sample the preview,
 * read text, or emit a user-selected color. Missing samples are inconclusive.
 */
public final class CameraAccentTrace {
    private CameraAccentTrace() {}

    public static void install() {
        if (!BuildConfig.DEBUG) return;
        try {
            if (!"com.android.camera".equals(Application.getProcessName())) return;
            installModeLabels();
            Class<?> type = BaseHook.findClassIfExists("com.android.camera.ui.ColorActivateTextView");
            if (type == null || !TextView.class.isAssignableFrom(type)) return;
            AtomicInteger remaining = new AtomicInteger(12);
            BaseHook.findAndHookMethod(type, "setActivated", boolean.class, new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    try {
                        if (remaining.get() <= 0 || param.isSkipped() || param.getHasThrowable()
                            || !(param.getThisObject() instanceof TextView view)
                            || !view.isActivated() || remaining.getAndDecrement() <= 0) return;
                        observe(view, null);
                    } catch (Throwable ignored) {
                        // Observation only.
                    }
                }
            });
        } catch (Throwable ignored) {
            // Missing or incompatible camera UI.
        }
    }

    // The mode strip uses setSelected, unlike the activated labels in submenus.
    // Each route is an exact camera formatter on a supported component.
    private enum Mode {
        THEME67("t9.z", "w", "android.widget.TextView", "MODE67_THEME"),
        FIXED67("C9.d0", "w", "android.widget.TextView", "MODE67_FIXED"),
        THEME66("p9.D", "k", "com.android.camera.ui.StrokeAdaptiveTextView", "MODE66_THEME"),
        FIXED66("y9.w", "k", "com.android.camera.ui.StrokeAdaptiveTextView", "MODE66_FIXED"),
        ALT67("com.xiaomi.camera.main.ui.view.ModeSelectView", "m",
            "com.xiaomi.camera.ui.widget.StrokeAdaptiveTextView", "MODE67_ALT");

        final String owner, name, text, label;

        Mode(String owner, String name, String text, String label) {
            this.owner = owner;
            this.name = name;
            this.text = text;
            this.label = label;
        }
    }

    private static void installModeLabels() {
        AtomicInteger budget = new AtomicInteger(12);
        for (Mode mode : Mode.values()) {
            try {
                Class<?> owner = BaseHook.findClassIfExists(mode.owner);
                if (owner == null) continue;
                Class<?> label = BaseHook.findClassIfExists(mode.text);
                if (label == null || !TextView.class.isAssignableFrom(label)) continue;
                boolean alternate = mode == Mode.ALT67;
                Method method = alternate ? owner.getDeclaredMethod(mode.name, boolean.class, label)
                    : owner.getDeclaredMethod(mode.name, boolean.class, boolean.class, boolean.class, label);
                if (method.getReturnType() != void.class || Modifier.isStatic(method.getModifiers())
                    || Modifier.isAbstract(method.getModifiers())) continue;
                BaseHook.hookMethod(method, new IMethodHook() {
                    @Override
                    public void after(HookParam param) {
                        try {
                            if (budget.get() <= 0 || param.isSkipped() || param.getHasThrowable()
                                || !(param.getArgs()[alternate ? 1 : 3] instanceof TextView view)
                                || !view.isSelected() || budget.getAndDecrement() <= 0) return;
                            observe(view, mode);
                        } catch (Throwable ignored) {
                            // Never interfere with the camera.
                        }
                    }
                });
            } catch (Throwable ignored) {
                // Other camera versions may not have this implementation.
            }
        }
    }

    // The delayed samples run on the view thread in a single camera process.
    private static long cameraVersion;

    private static boolean inModeStrip(TextView view, Mode mode) throws Exception {
        String owner = mode == Mode.ALT67 ? mode.owner : "com.android.camera.ui.ModeSelectView";
        ViewParent parent = view.getParent();
        for (int i = 0; i < 8 && parent instanceof View container; ++i) {
            if (container.getAlpha() <= 0f) return false;
            if (owner.equals(container.getClass().getName())) {
                if (!"mode_select_view".equals(view.getResources().getResourceEntryName(container.getId())))
                    return false;
                if (cameraVersion == 0) {
                    cameraVersion = view.getContext().getPackageManager()
                        .getPackageInfo("com.android.camera", 0).getLongVersionCode();
                }
                return cameraVersion == (mode == Mode.THEME66 || mode == Mode.FIXED66 ? 660005705L : 670006204L);
            }
            parent = container.getParent();
        }
        return false;
    }

    private static void observe(TextView view, Mode mode) {
        WeakReference<TextView> ref = new WeakReference<>(view);
        for (int i = 1; i <= 3; ++i) {
            view.postDelayed(() -> sample(ref.get(), mode), i * 1000L);
        }
    }

    private static void sample(TextView view, Mode mode) {
        try {
            if (view == null || !view.isAttachedToWindow() || !view.isShown() || !view.hasWindowFocus()
                || view.getAlpha() <= 0f || !view.getGlobalVisibleRect(new Rect())) return;
            if (mode == null ? !view.isActivated() : !view.isSelected() || !inModeStrip(view, mode)) return;
            String status = switch (view.getCurrentTextColor()) {
                case 0xff18cea4 -> "_A";
                case 0xff7134ef -> "_B";
                default -> "_OTHER";
            };
            Log.i("HCTargetPath", (mode == null ? "ACCENT" : mode.label) + status);
        } catch (Throwable ignored) {
            // Observation only.
        }
    }
}
