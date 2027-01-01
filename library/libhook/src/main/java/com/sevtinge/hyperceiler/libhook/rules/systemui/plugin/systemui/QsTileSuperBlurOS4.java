/*
 * This file is part of HyperCeiler.

 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.

 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.

 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.

 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Point;
import android.view.View;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** 使用系统插件的材质与配色，等磁贴动画结束后再应用。 */
final class QsTileSuperBlurOS4 {
    private static final String PREFIX = "miui.systemui.controlcenter.qs.tileview.";

    private QsTileSuperBlurOS4() {}

    public static void initQsTileSuperBlur(ClassLoader loader) {
        install(loader, false);
        install(loader, true);
    }

    private static void install(ClassLoader loader, boolean card) {
        try {
            Class<?> owner = loader.loadClass(PREFIX + (card ? "QSCardItemView" : "QSTileItemIconView"));
            if (!View.class.isAssignableFrom(owner)) return;
            Blend blend = new Blend(loader, owner, card);
            if (card) {
                Method update = owner.getDeclaredMethod("updateBlurBlendBackground", boolean.class);
                Method animate = owner.getDeclaredMethod("animateMaterialBackground", float.class);
                BaseHook.hookMethod(update, blend);
                BaseHook.hookMethod(animate, blend);
            } else {
                BaseHook.hookMethod(owner.getDeclaredMethod("applyTileBackgroundStyle", float.class, float.class), blend);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // 不同版本插件的普通磁贴和大卡片可以独立使用。
        }
    }

    private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        Field result = BaseHook.findFieldIfExists(owner, name);
        if (result == null || result.getDeclaringClass() != owner) throw new NoSuchFieldException(name);
        return result;
    }

    private static MethodHandle method(Class<?> owner, String name, Class<?>... parameters)
            throws ReflectiveOperationException {
        Method result = BaseHook.findMethodExactIfExists(owner, name, parameters);
        if (result == null || result.getDeclaringClass() != owner) throw new NoSuchMethodException(name);
        return MethodHandles.lookup().unreflect(result);
    }

    // 玻璃材质接口可选，保留系统当前材质模式。
    private static final class Glass {
        private final MethodHandle mode;
        private final MethodHandle fromColor;
        private final MethodHandle toColor;
        private final MethodHandle fromGlass;
        private final MethodHandle toGlass;
        private final MethodHandle style;
        private final Field lights;
        private final Field source;
        private final Field colors;
        private Tokens cached;

        // 插件单例提供固定的玻璃材质参数。
        // 视图、光照和动态颜色均需在回调中重新取得。
        private record Tokens(Object normal, Object active, Object colorProvider) {}

        static Glass find(ClassLoader loader, Class<?> owner) {
            try {
                return new Glass(loader, owner);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }

        Glass(ClassLoader loader, Class<?> owner) throws ReflectiveOperationException {
            Class<?> bg = loader.loadClass("miui.systemui.util.MiBackgroundStyle");
            Class<?> blend = loader.loadClass("miui.systemui.util.MiuiColorBlendToken");
            mode = method(bg, "isBionicsMode");
            source = field(bg, "INSTANCE");
            colors = field(blend, "INSTANCE");
            lights = field(owner, "currentLightParams");
            fromColor = method(blend, "getCC_TILE_DEFAULT_BLEND_COLORS");
            toColor = method(blend, "getCC_TILE_ON_BLEND_COLORS");
            fromGlass = method(bg, "getDEFAULT_GLASS_TOKEN");
            toGlass = method(bg, "getVOLUMPANEL_COLLAPSED_OPEN_GLASS_TOKEN");
            Class<?> color = fromColor.type().returnType();
            Class<?> glass = fromGlass.type().returnType();
            style = method(bg, "setMiBackgroundStyle", View.class, color, color, float.class,
                    glass, glass, float.class, boolean.class, boolean.class, float.class, lights.getType());
        }

        private Tokens tokens() throws Throwable {
            Tokens known = cached;
            if (known != null) return known;
            Object bg = source.get(null);
            Object provider = colors.get(null);
            if (bg == null || provider == null) return null;
            Object normal = fromGlass.invoke(bg);
            Object active = toGlass.invoke(bg);
            if (normal == null || active == null) return null;
            cached = new Tokens(normal, active, provider);
            return cached;
        }

        // 点亮时复用收起状态下滑杆的玻璃材质。
        // 图标复用时，系统会先恢复自己的样式。
        void active(View owner, View target) throws Throwable {
            Object light = lights.get(owner);
            if (light == null) return;
            Tokens t = tokens();
            if (t == null) return;
            Object off = fromColor.invoke(t.colorProvider());
            Object on = toColor.invoke(t.colorProvider());
            if (off == null || on == null) return;
            style.invoke(target, off, on, 1f, t.normal(), t.active(), 1f, true, true, 0f, light);
        }
    }

    private static final class Blend implements IMethodHook {
        private final Field state;
        private final Field value;
        private final Field disabled;
        private final Field card;
        private final Field detail;
        private final Field icon;
        private final Field pluginContext;
        private final Field activeColor;
        private final MethodHandle restricted;
        private final MethodHandle enabled;
        private final MethodHandle material;
        private final MethodHandle apply;
        private final Glass glass;
        private Palette palette;

        Blend(ClassLoader loader, Class<?> owner, boolean large) throws ReflectiveOperationException {
            glass = large ? null : Glass.find(loader, owner);
            state = field(owner, "state");
            Class<?> type = state.getType();
            value = field(type, "state");
            disabled = field(type, "disabledByPolicy");
            activeColor = large ? null : field(type, "activeBgColor");
            card = large ? null : field(owner, "card");
            detail = large ? null : field(owner, "isDetailTile");
            icon = large ? null : field(owner, "icon");
            pluginContext = large ? null : field(owner, "pluginContext");
            restricted = method(owner, "isRestrictedState");
            enabled = method(owner, large ? "getBackgroundBlendEnabled" : "getApplyBlendStyle");
            material = method(loader.loadClass("miui.systemui.controlcenter.utils.ControlCenterUtils"),
                    "getBackgroundMaterialOpenedWithoutSuperPower", Context.class);
            apply = method(loader.loadClass("miui.systemui.util.MiBlurCompat"),
                    "setMiBackgroundBlendColorConfig", View.class, ArrayList.class);
        }

        @Override
        public void after(HookParam param) {
            if (param.getThrowable() != null) return;
            Object[] args = param.getArgs();
            if (!atEndpoint(args)) return;
            try {
                update((View) param.getThisObject(), args);
            } catch (VirtualMachineError | ThreadDeath fatal) {
                throw fatal;
            } catch (Throwable ignored) {
                // 插件版本不兼容时保留系统已经绘制的背景。
            }
        }

        private boolean atEndpoint(Object[] args) {
            if (icon == null) return !(args[0] instanceof Float progress) || progress == 1f;
            float progress = (float) args[0];
            return (progress == 0f || progress == 1f) && (float) args[1] == 0f;
        }

        private boolean matches(View owner, Object current, int level, Object[] args) throws IllegalAccessException {
            if (level != 1 && level != 2) return false;
            if (icon == null) return true;
            return !card.getBoolean(owner) && !detail.getBoolean(owner)
                    && activeColor.getInt(current) != 1 && (float) args[0] == level - 1;
        }

        private boolean supportsMaterial(View owner) throws Throwable {
            return !(boolean) restricted.invoke(owner) && (boolean) enabled.invoke(owner)
                    && (boolean) material.invoke(owner.getContext());
        }

        private void update(View owner, Object[] args) throws Throwable {
            Object current = state.get(owner);
            if (current == null || disabled.getBoolean(current)) return;
            int level = value.getInt(current);
            if (!matches(owner, current, level, args) || !supportsMaterial(owner)) return;

            View target = icon == null ? owner : (View) icon.get(owner);
            if (target == null) return;
            if (glass != null && (boolean) glass.mode.invoke()) {
                if (level == 2) glass.active(owner, target);
                return;
            }
            applyPalette(owner, target, level);
        }

        private void applyPalette(View owner, View target, int level) throws Throwable {
            // 普通磁贴图标持有系统界面上下文，配色必须从插件资源读取。
            Context plugin = icon == null ? owner.getContext() : (Context) pluginContext.get(owner);
            if (plugin == null) return;
            Resources res = plugin.getResources();
            if (palette == null || !palette.matches(res)) palette = new Palette(plugin);
            ArrayList<Point> selected = level == 2 ? palette.active : palette.normal;
            if (selected != null) apply.invoke(target, selected);
        }
    }

    /** 系统数组按颜色、混合模式成对存放。 */
    private static final class Palette {
        private final WeakReference<Resources> resources;
        private final Configuration configuration;
        final ArrayList<Point> active;
        final ArrayList<Point> normal;

        Palette(Context plugin) {
            Resources res = plugin.getResources();
            resources = new WeakReference<>(res);
            configuration = new Configuration(res.getConfiguration());
            String pkg = plugin.getPackageName();
            active = read(res, pkg, "miui_seekbar_fg_blend_colors_collapsed");
            normal = read(res, pkg, "cc_tile_default_blend_colors");
        }

        boolean matches(Resources res) {
            return resources.get() == res && configuration.equals(res.getConfiguration());
        }

        private static ArrayList<Point> read(Resources res, String pkg, String name) {
            int id = res.getIdentifier(name, "array", pkg);
            if (id == 0) return null;
            try {
                int[] values = res.getIntArray(id);
                if (values.length < 2 || values.length % 2 != 0) return null;
                ArrayList<Point> pairs = new ArrayList<>(values.length / 2);
                for (int i = 0; i < values.length; i += 2) pairs.add(new Point(values[i], values[i + 1]));
                return pairs;
            } catch (Resources.NotFoundException ignored) {
                return null;
            }
        }
    }
}
