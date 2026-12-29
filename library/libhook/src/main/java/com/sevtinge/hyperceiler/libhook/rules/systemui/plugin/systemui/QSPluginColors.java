// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui;

import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.widget.ImageView;
import android.widget.TextView;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** Recent plugins create their own drawable layers and no longer share an iconColor field. */
final class QSPluginColors {
    private static final String PREFIX = "miui.systemui.controlcenter.qs.tileview.";
    private static final String STATE = "com.android.systemui.plugins.qs.QSTile$State";

    private QSPluginColors() {}

    private static Method method(Class<?> type, String name, Class<?>... parameters)
            throws ReflectiveOperationException {
        Method m = type.getDeclaredMethod(name, parameters);
        m.setAccessible(true);
        return m;
    }

    private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static boolean active(Object state) {
        return state != null && BaseHook.getIntField(state, "state") == 2;
    }

    private static boolean ordinary(Object view, Object state) {
        return state != null && !BaseHook.getBooleanField(view, "card")
                && !BaseHook.getBooleanField(view, "isDetailTile")
                && BaseHook.getIntField(state, "activeBgColor") != 1;
    }

    private interface Action {
        void apply(HookParam param) throws ReflectiveOperationException;
    }

    private static void after(Method method, Action action) {
        BaseHook.hookMethod(method, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                try {
                    action.apply(param);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                    // A different theme or a partially constructed view can lack a drawable.
                }
            }
        });
    }

    private static void tint(Drawable drawable, int color) {
        if (drawable != null) drawable.mutate().setTint(color);
    }

    private static void tileBackground(Drawable drawable, int color) {
        // An SRC_IN tint inherits the stock fill's alpha. A solid shape can
        // take the selected ARGB directly without changing corners or animation.
        if (color != -1 && drawable instanceof GradientDrawable shape && !shape.isStateful()) {
            var fill = shape.getColor();
            if (fill != null && !fill.isStateful() && shape.getColors() == null) {
                if (fill.getDefaultColor() != color) {
                    shape.mutate();
                    shape.setColor(color);
                }
                return;
            }
        }
        tint(drawable, color);
    }

    // For active tiles use the plugin's drawable branch instead of its material overlay.
    // Leave the off, restricted and unavailable states to the original theme.
    private static void preferDrawable(Method blend, Field state, boolean card, boolean shape) {
        after(blend, p -> {
            if (!Boolean.TRUE.equals(p.getResult())) return;
            Object view = p.getThisObject();
            Object current = state.get(view);
            if (!card && !ordinary(view, current)) return;
            if (shape || active(current)) p.setResult(false);
        });
    }

    static void installShape(Class<?> type) {
        try {
            Method blend = method(type, "getApplyBlendStyle");
            Field state = field(type, "state");
            if (blend.getReturnType() == boolean.class) preferDrawable(blend, state, false, true);
        } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
            // Older versions already use shape drawables.
        }
    }

    static boolean installSmall(ClassLoader loader, int background, int foreground) {
        try {
            Class<?> type = loader.loadClass(PREFIX + "QSTileItemIconView");
            Class<?> state = loader.loadClass(STATE);
            Method blend = method(type, "getApplyBlendStyle");
            Method bg = method(type, "getActiveBackgroundDrawable", state);
            Method icon = method(type, "drawableTint", state, Drawable.class);
            Field current = field(type, "state");
            if (blend.getReturnType() != boolean.class || !Drawable.class.isAssignableFrom(bg.getReturnType())
                    || !state.isAssignableFrom(current.getType())) return false;

            after(bg, p -> {
                Object tile = p.getArgs()[0];
                if (p.getResult() instanceof Drawable drawable && ordinary(p.getThisObject(), tile)) {
                    if (active(tile)) tileBackground(drawable, background);
                    else tint(drawable, background);
                }
            });
            after(icon, p -> {
                Object[] args = p.getArgs();
                if (args[1] instanceof Drawable drawable && active(args[0]) && ordinary(p.getThisObject(), args[0])) {
                    tint(drawable, foreground);
                }
            });
            preferDrawable(blend, current, false, false);
            return true;
        } catch (ReflectiveOperationException | LinkageError | SecurityException unsupported) {
            return false;
        }
    }

    static boolean installCard(ClassLoader loader, int background, int foreground) {
        try {
            Class<?> type = loader.loadClass(PREFIX + "QSCardItemView");
            Class<?> icon = loader.loadClass(PREFIX + "QSCardItemIconView");
            Class<?> state = loader.loadClass(STATE);
            Method blend = method(type, "getBackgroundBlendEnabled");
            Method setEnabledBg = method(type, "setEnabledBg", Drawable.class);
            Method setIcon = method(icon, "setIcon", state, boolean.class);
            Method image = method(icon, "getIconView");
            Method update = method(type, "updateState", state, boolean.class, boolean.class);
            Method binding = method(type, "getBinding");
            Field current = field(type, "state");
            Field title = field(binding.getReturnType(), "title");
            Field status = field(binding.getReturnType(), "status");
            if (blend.getReturnType() != boolean.class || !state.isAssignableFrom(current.getType())) return false;

            // The plugin owns the drawable's shape, alpha animation and corner radius.
            after(setEnabledBg, p -> {
                if (p.getArgs()[0] instanceof Drawable drawable) tint(drawable, background);
            });
            after(setIcon, p -> {
                if (active(p.getArgs()[0]) && image.invoke(p.getThisObject()) instanceof ImageView view) {
                    tint(view.getDrawable(), foreground);
                }
            });
            after(update, p -> {
                if (!active(p.getArgs()[0])) return;
                Object views = binding.invoke(p.getThisObject());
                if (views == null) return;
                if (title.get(views) instanceof TextView t) t.setTextColor(foreground);
                Object tile = p.getArgs()[0];
                if (tile.getClass().getName().endsWith("$TrafficState")
                        && BaseHook.getBooleanField(tile, "warning")) return;
                if (status.get(views) instanceof TextView s) s.setTextColor(foreground);
            });
            preferDrawable(blend, current, true, false);
            return true;
        } catch (ReflectiveOperationException | LinkageError | SecurityException unsupported) {
            return false;
        }
    }
}
