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
import com.sevtinge.hyperceiler.libhook.rules.home.dock.HomeLayoutNativeEndpointOS4;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/**
 * Adapted from HyperCeiler PR #1957. OS4's launcher may omit resolvedType when
 * sending an APK. Keep its payload and grants on the inner intent.
 */
public final class AllowShareApkFrameworkOS4 extends BaseHook {
    private static final String TAG = "AllowShareApkFrameworkOS4";
    private static final String TARGET_CALLER = "com.miui.home";
    private static final String APK_TYPE = "application/vnd.android.package-archive";
    private static volatile boolean installed;

    public static boolean isInstalled() {
        return installed;
    }

    @Override
    public void init() {
        registerHotReloadCleanup(() -> installed = false);
        Class<?> activityStarter = findClassIfExists("com.android.server.wm.ActivityStarter");
        if (activityStarter != null) {
            installed = findAndHookMethod(activityStarter, "execute", new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    safeFixRequest(param.getThisObject(), true);
                }
            }) != null;
        }

        Class<?> requestClass = findClassIfExists("com.android.server.wm.ActivityStarter$Request");
        if (requestClass != null) {
            var handles = hookAllMethods(requestClass, "resolveActivity", new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    safeFixRequest(param.getThisObject(), false);
                }
            });
            if (!handles.isEmpty()) installed = true;
        }
    }

    private static void safeFixRequest(Object receiver, boolean fromStarter) {
        if (!HomeLayoutNativeEndpointOS4.launcherShareRequested()) return;
        try {
            Object request = fromStarter ? getObjectField(receiver, "mRequest") : receiver;
            if (request == null || !TARGET_CALLER.equals(getObjectField(request, "callingPackage")))
                return;
            if (!(getObjectField(request, "intent") instanceof Intent intent)
                || intent.getComponent() != null || intent.getPackage() != null
                || !APK_TYPE.equals(intent.getType()) || !isSendAction(intent.getAction())) return;

            wrapIntoChooser(request, intent);
        } catch (Throwable t) {
            XposedLog.d(TAG, "android", "Failed to handle launcher APK share: " + t.getMessage());
        }
    }

    private static boolean isSendAction(String action) {
        return Intent.ACTION_SEND.equals(action) || Intent.ACTION_SEND_MULTIPLE.equals(action);
    }

    private static void wrapIntoChooser(Object request, Intent intent) {
        Object resolvedType = getObjectField(request, "resolvedType");
        try {
            Intent chooser = Intent.createChooser(intent, null);
            chooser.addFlags(intent.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK);
            // The outer chooser has no MIME type, even when the launcher supplied one.
            if (resolvedType != null) setObjectField(request, "resolvedType", null);
            setObjectField(request, "intent", chooser);
        } catch (Throwable t) {
            setObjectField(request, "resolvedType", intent.getType());
            XposedLog.d(TAG, "android", "createChooser fallback to resolvedType: " + t.getMessage());
            return;
        }
        XposedLog.d(TAG, "android", "Wrapped launcher APK share in ACTION_CHOOSER, stream="
            + intent.hasExtra(Intent.EXTRA_STREAM) + ", clip=" + (intent.getClipData() != null));
    }
}
