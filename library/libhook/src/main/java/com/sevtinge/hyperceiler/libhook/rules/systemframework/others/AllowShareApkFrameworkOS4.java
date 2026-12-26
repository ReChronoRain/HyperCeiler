/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.systemframework.others;

import android.content.Intent;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/**
 * Fixes HyperOS 4 launcher (com.miui.home) long-press Share APK failure (-91 / START_INTENT_NOT_RESOLVED).
 *
 * <p>On HyperOS 4, {@code libhyper_os_ui_public.so!Scene_start_activity} hardcodes
 * {@code resolved_type = None (null)} when invoking {@code IActivityManager::startActivity},
 * causing {@code IntentResolver} to match 0 targets for {@code com.miui.home}'s implicit
 * {@code ACTION_SEND} ({@code application/vnd.android.package-archive}) intent.</p>
 */
public class AllowShareApkFrameworkOS4 extends BaseHook {

    private static final String TAG = "AllowShareApkFrameworkOS4";
    private static final String TARGET_CALLER = "com.miui.home";

    @Override
    public void init() {
        Class<?> activityStarter = findClassIfExists("com.android.server.wm.ActivityStarter");
        if (activityStarter != null) {
            findAndHookMethod(activityStarter, "execute", new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    safeFixRequest("execute", getObjectField(param.getThisObject(), "mRequest"));
                }
            });
        }

        Class<?> requestClass = findClassIfExists("com.android.server.wm.ActivityStarter$Request");
        if (requestClass != null) {
            hookAllMethods(requestClass, "resolveActivity", new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    safeFixRequest("resolveActivity", param.getThisObject());
                }
            });
        }
    }

    private static void safeFixRequest(String stage, Object request) {
        try {
            fixRequest(request);
        } catch (Throwable t) {
            XposedLog.d(TAG, "android", stage + " hook error: " + t.getMessage());
        }
    }

    private static void fixRequest(Object request) {
        Intent intent = extractTargetIntent(request);
        if (intent == null) {
            return;
        }
        String type = intent.getType();
        if (isSendAction(intent.getAction()) && tryWrapIntoChooser(request, intent, type)) {
            return;
        }
        setObjectField(request, "resolvedType", type);
        XposedLog.d(TAG, "android",
            "Filled resolvedType=" + type + " for com.miui.home action=" + intent.getAction());
    }

    private static Intent extractTargetIntent(Object request) {
        if (request == null || !TARGET_CALLER.equals(getObjectField(request, "callingPackage"))) {
            return null;
        }
        if (hasText(getObjectField(request, "resolvedType"))) {
            return null;
        }
        Object intentObj = getObjectField(request, "intent");
        if (!(intentObj instanceof Intent)) {
            return null;
        }
        Intent intent = (Intent) intentObj;
        return intent.getComponent() == null && hasText(intent.getType()) ? intent : null;
    }

    private static boolean hasText(Object value) {
        return value instanceof String && !((String) value).isEmpty();
    }

    private static boolean isSendAction(String action) {
        return Intent.ACTION_SEND.equals(action) || Intent.ACTION_SEND_MULTIPLE.equals(action);
    }

    private static boolean tryWrapIntoChooser(Object request, Intent intent, String type) {
        try {
            Intent chooser = Intent.createChooser(intent, null);
            if ((intent.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0) {
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
            setObjectField(request, "intent", chooser);
            XposedLog.d(TAG, "android",
                "Wrapped com.miui.home " + intent.getAction() + " (" + type + ") into ACTION_CHOOSER");
            return true;
        } catch (Throwable t) {
            XposedLog.d(TAG, "android", "createChooser fallback to resolvedType: " + t.getMessage());
            return false;
        }
    }
}
