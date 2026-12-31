/*
 * 本文件属于 HyperCeiler 项目。
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** 四代桌面状态栏和控制中心分别测量无线网络图标，旧版的屏蔽列表无法单独控制新版视图。 */
public final class WifiIconOS4 extends BaseHook {
    static final String PREFIX = "com.android.systemui.statusbar.";
    static final String WIFI = "wifi";

    @Override
    public void init() {
        int mode = PrefsBridge.getStringAsInt("system_ui_status_bar_icon_wifi", 0);
        if (mode != 2 && mode != 11 && mode != 12) return;
        try {
            Targets targets = resolve();
            if (targets == null) return;
            if (installViews(targets, mode)) {
                MiuiWifiGroups.install(mode, targets.location());
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            debugCallbackError("解析无线网络图标", error);
        }
    }

    private record Targets(Class<?> wifi, Class<?> location, Field group, Method add, Method visible) {}

    private static Targets resolve() throws ReflectiveOperationException {
        Class<?> manager = findClassIfExists(PREFIX + "phone.ui.IconManager");
        Class<?> holder = findClassIfExists(PREFIX + "phone.StatusBarIconHolder");
        Class<?> displayable = findClassIfExists(PREFIX + "StatusIconDisplayable");
        Class<?> location = findClassIfExists(PREFIX + "phone.StatusBarLocation");
        Class<?> wifi = findClassIfExists(PREFIX + "pipeline.wifi.ui.view.ModernStatusBarWifiView");
        Class<?> modern = findClassIfExists(PREFIX + "pipeline.shared.ui.view.ModernStatusBarView");
        if (manager == null || holder == null || displayable == null || location == null
            || wifi == null || modern == null || !location.isEnum()
            || !modern.isAssignableFrom(wifi) || !displayable.isAssignableFrom(wifi)) return null;

        Field group = manager.getField("mLocation");
        Method add = manager.getDeclaredMethod("addHolder", int.class, String.class, boolean.class, holder);
        Method visible = wifi.getMethod("isIconVisible");
        if (group.getType() != location || Modifier.isStatic(group.getModifiers())
            || add.getReturnType() != displayable || Modifier.isStatic(add.getModifiers())
            || visible.getReturnType() != boolean.class || Modifier.isStatic(visible.getModifiers())
            || (visible.getDeclaringClass() != modern && visible.getDeclaringClass() != wifi)) return null;
        return new Targets(wifi, location, group, add, visible);
    }

    private boolean installViews(Targets targets, int mode) {
        // 图标列表重建时不保留旧视图或其上下文。
        Set<Object> hidden = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
        XposedInterface.HookHandle registration = hookMethod(targets.add(), new IMethodHook() {
            @Override
            public void after(HookParam param) {
                remember(param, targets, mode, hidden);
            }
        });
        if (registration == null) return false;
        try {
            if (hookMethod(targets.visible(), new Visibility(targets.wifi(), hidden)) != null) return true;
        } catch (RuntimeException error) {
            debugCallbackError("无线网络图标可见性", error);
        }
        registration.unhook();
        return false;
    }

    private void remember(HookParam param, Targets targets, int mode, Set<Object> hidden) {
        if (param.getThrowable() != null || !targets.wifi().isInstance(param.getResult())) return;
        Object view = param.getResult();
        Object slot = param.getArgs()[1];
        try {
            Object value = targets.group().get(param.getThisObject());
            if ((WIFI.equals(slot) || "demo_wifi".equals(slot))
                && value instanceof Enum<?> region && hides(mode, region.name())) {
                hidden.add(view);
            } else {
                hidden.remove(view);
            }
        } catch (IllegalAccessException | RuntimeException error) {
            debugCallbackError("无线网络图标位置", error);
        }
    }

    private record Visibility(Class<?> wifi, Set<Object> hidden) implements IMethodHook {
        @Override
        public void after(HookParam param) {
            Object view = param.getThisObject();
            if (wifi.isInstance(view) && param.getThrowable() == null
                && Boolean.TRUE.equals(param.getResult()) && hidden.contains(view)) {
                param.setResult(false);
            }
        }
    }

    static boolean hides(int mode, String location) {
        return switch (location) {
            case "HOME", "KEYGUARD", "QS_FAKE" -> mode == 2 || mode == 11;
            case "QS" -> mode == 2 || mode == 12;
            default -> false;
        };
    }
}
