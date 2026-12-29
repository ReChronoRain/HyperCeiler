/*
 * This file is part of HyperCeiler.
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all;

import android.util.Log;
import android.view.ViewGroup;

import com.sevtinge.hyperceiler.libhook.BuildConfig;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import static com.sevtinge.hyperceiler.libhook.base.BaseHook.findClassIfExists;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.hookMethod;

/** MIUI containers also filter by slot, independently of IconManager's block list.
 * Use their normal layout invalidation, including after cutout policy updates. */
final class MiuiWifiGroups {
    private static final String PREFIX = "com.android.systemui.statusbar.";
    private static final String WIFI = "wifi";

    private MiuiWifiGroups() {}

    static void install(int mode) {
        if (mode != 2 && mode != 11 && mode != 12) return;
        Class<?> container = findClassIfExists(PREFIX + "views.MiuiStatusIconContainer");
        Class<?> location = findClassIfExists(PREFIX + "phone.StatusBarLocation");
        Class<?> adapter = findClassIfExists(PREFIX + "pipeline.wifi.ui.WifiUiAdapter");
        Class<?> model = findClassIfExists(PREFIX + "pipeline.wifi.ui.viewmodel.LocationBasedWifiViewModel");
        if (adapter == null || model == null || container == null || location == null
            || !location.isEnum() || !ViewGroup.class.isAssignableFrom(container)) return;

        XposedInterface.HookHandle reset = null;
        try {
            Method bind = adapter.getDeclaredMethod("bindGroup", ViewGroup.class, location);
            Method add = container.getMethod("addIgnoredSlots", List.class);
            Method replace = container.getMethod("setIgnoredSlots", List.class);
            if (Modifier.isStatic(bind.getModifiers()) || bind.getReturnType() != model
                || !slotMethod(add, container) || !slotMethod(replace, container)) return;
            Set<Object> groups = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
            reset = hookMethod(replace, new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    if (!groups.contains(param.getThisObject())
                        || !(param.getArgs()[0] instanceof List<?> input) || input.contains(WIFI)) return;
                    List<Object> copy = new ArrayList<>(input);
                    copy.add(WIFI);
                    param.getArgs()[0] = copy;
                }
            });
            if (reset == null) return;
            if (hookMethod(bind, new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    if (param.getThrowable() != null || !model.isInstance(param.getResult())) return;
                    Object group = param.getArgs()[0];
                    if (!container.isInstance(group)) return;
                    if (!(param.getArgs()[1] instanceof Enum<?> region)
                        || !WifiIconOS4.hides(mode, region.name())) {
                        groups.remove(group);
                        return;
                    }
                    try {
                        // addIgnoredSlots de-duplicates in the ROM and requests layout.
                        add.invoke(group, Collections.singletonList(WIFI));
                        if (groups.add(group) && BuildConfig.DEBUG) Log.d("HCWifiOS4", "group applied");
                    } catch (ReflectiveOperationException | RuntimeException error) {
                        if (BuildConfig.DEBUG) Log.d("HCWifiOS4", "group unavailable");
                    }
                }
            }) != null) {
                if (BuildConfig.DEBUG) Log.d("HCWifiOS4", "groups ready");
                return;
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            if (BuildConfig.DEBUG) Log.d("HCWifiOS4", "groups unavailable");
        }
        if (reset != null) reset.unhook();
    }

    private static boolean slotMethod(Method method, Class<?> owner) {
        return method.getDeclaringClass() == owner && method.getReturnType() == void.class
            && !Modifier.isStatic(method.getModifiers());
    }
}
