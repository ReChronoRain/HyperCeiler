/*
 * This file is part of HyperCeiler.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all;

import android.util.Log;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.BuildConfig;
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

/** The modern Wi-Fi branch of IconManager.addHolder ignores the legacy blocked flag.
 * Both OS4 containers use isIconVisible for measurement and layout. Keep the real
 * network state, binding, slot indexes and visibility of every other group intact.
 */
public final class WifiIconOS4 extends BaseHook {
    private static final String PREFIX = "com.android.systemui.statusbar.";

    @Override
    public void init() {
        int mode = PrefsBridge.getStringAsInt("system_ui_status_bar_icon_wifi", 0);
        if (mode != 2 && mode != 11 && mode != 12) return;
        if (BuildConfig.DEBUG) Log.d("HCWifiOS4", "mode enabled");

        Class<?> manager = findClassIfExists(PREFIX + "phone.ui.IconManager");
        Class<?> holder = findClassIfExists(PREFIX + "phone.StatusBarIconHolder");
        Class<?> displayable = findClassIfExists(PREFIX + "StatusIconDisplayable");
        Class<?> location = findClassIfExists(PREFIX + "phone.StatusBarLocation");
        Class<?> wifi = findClassIfExists(PREFIX + "pipeline.wifi.ui.view.ModernStatusBarWifiView");
        Class<?> modern = findClassIfExists(PREFIX + "pipeline.shared.ui.view.ModernStatusBarView");
        if (manager == null || holder == null || displayable == null || location == null
            || wifi == null || modern == null || !location.isEnum()
            || !modern.isAssignableFrom(wifi) || !displayable.isAssignableFrom(wifi)) return;

        try {
            Field group = manager.getField("mLocation");
            Method add = manager.getDeclaredMethod("addHolder", int.class, String.class, boolean.class, holder);
            Method visible = wifi.getMethod("isIconVisible");
            if (group.getType() != location || Modifier.isStatic(group.getModifiers())
                || add.getReturnType() != displayable || Modifier.isStatic(add.getModifiers())
                || visible.getReturnType() != boolean.class || Modifier.isStatic(visible.getModifiers())
                || (visible.getDeclaringClass() != modern && visible.getDeclaringClass() != wifi)) return;

            // Views are replaced when the lists refresh. Do not retain old views,
            // managers or their contexts. Unrecognized locations keep the ROM result.
            Set<Object> hidden = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
            XposedInterface.HookHandle registration = hookMethod(add, new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    if (param.getThrowable() != null || !wifi.isInstance(param.getResult())) return;
                    Object view = param.getResult();
                    Object slot = param.getArgs()[1];
                    try {
                        Object value = group.get(param.getThisObject());
                        if (("wifi".equals(slot) || "demo_wifi".equals(slot))
                            && value instanceof Enum<?> region && hides(mode, region.name())) {
                            hidden.add(view);
                        } else {
                            hidden.remove(view);
                        }
                    } catch (IllegalAccessException | RuntimeException error) {
                        debugCallbackError("Wi-Fi icon location", error);
                    }
                }
            });
            if (registration == null) return;
            try {
                if (hookMethod(visible, new IMethodHook() {
                    @Override
                    public void after(HookParam param) {
                        Object view = param.getThisObject();
                        if (wifi.isInstance(view) && param.getThrowable() == null
                            && Boolean.TRUE.equals(param.getResult()) && hidden.contains(view)) {
                            param.setResult(false);
                        }
                    }
                }) != null) {
                    if (BuildConfig.DEBUG) Log.d("HCWifiOS4", "views ready");
                    MiuiWifiGroups.install(mode);
                    return;
                }
            } catch (RuntimeException error) {
                debugCallbackError("Wi-Fi icon visibility", error);
            }
            registration.unhook();
        } catch (ReflectiveOperationException | RuntimeException error) {
            debugCallbackError("OS4 Wi-Fi icon support", error);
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
