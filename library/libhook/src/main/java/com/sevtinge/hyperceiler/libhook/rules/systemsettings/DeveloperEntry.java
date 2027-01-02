// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemsettings;

import android.content.ContentResolver;
import android.content.Context;
import android.provider.Settings;
import android.view.View;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public final class DeveloperEntry extends BaseHook {
    public static final String FIVE_TAPS = "hyperceiler_developer_entry_five_taps";

    @Override
    public void init() {
        install("com.android.settings.device.MiuiVersionNameCard");
        install("com.android.settings.device.controller.MiuiVersionController");
    }

    private void install(String name) {
        Class<?> type = findClassIfExists(name);
        if (type == null) return;
        try {
            if (type.getDeclaredField("mDevHitCountdown").getType() != int.class) return;
            type.getDeclaredMethod("refreshDevHitCountdown");
            type.getDeclaredMethod("openDevOption");
        } catch (ReflectiveOperationException ignored) {
            return;
        }
        hookCountdownRefresh(type);
        hookDeveloperOptionOpen(type);
    }

    private static void hookCountdownRefresh(Class<?> type) {
        // 只修改由本模块关闭后的一次原厂七次计数。保留用户校验、设备管理限制和系统原有开启流程。
        findAndHookMethod(type, "refreshDevHitCountdown", new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Object card = param.getThisObject();
                ContentResolver resolver = resolverFor(card);
                if (resolver == null || Settings.Secure.getInt(resolver, FIVE_TAPS, 0) != 1) return;
                if (Settings.Global.getInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, -1) == 1) {
                    Settings.Secure.putString(resolver, FIVE_TAPS, null);
                } else if (getIntField(card, "mDevHitCountdown") == 7) {
                    setIntField(card, "mDevHitCountdown", 5);
                }
            }
        });
    }

    private static void hookDeveloperOptionOpen(Class<?> type) {
        findAndHookMethod(type, "openDevOption", new IMethodHook() {
            @Override
            public void after(HookParam param) {
                ContentResolver resolver = resolverFor(param.getThisObject());
                if (resolver != null && Settings.Secure.getInt(resolver, FIVE_TAPS, 0) == 1
                        && Settings.Global.getInt(resolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, -1) == 1) {
                    Settings.Secure.putString(resolver, FIVE_TAPS, null);
                }
            }
        });
    }

    private static ContentResolver resolverFor(Object card) {
        Object context = card instanceof View view ? view.getContext() : getObjectField(card, "mContext");
        return context instanceof Context c ? c.getContentResolver() : null;
    }
}
