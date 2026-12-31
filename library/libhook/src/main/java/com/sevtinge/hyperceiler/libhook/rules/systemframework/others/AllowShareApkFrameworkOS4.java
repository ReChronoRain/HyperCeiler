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

import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.rules.home.dock.HomeLayoutNativeEndpointOS4;

import java.util.concurrent.atomic.AtomicReference;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/**
 * Adapted from HyperCeiler PR #1957. OS4's launcher omits resolvedType when
 * starting an implicit APK share. Repair resolvedType in place (and restore
 * missing ClipData for URI grants) without wrapping into a nested chooser.
 */
public final class AllowShareApkFrameworkOS4 extends BaseHook {
    private static final String TAG = "AllowShareApkFrameworkOS4";
    private static final String TARGET_CALLER = "com.miui.home";
    private static final String APK_TYPE = "application/vnd.android.package-archive";
    private static final AtomicReference<AllowShareApkFrameworkOS4> ACTIVE = new AtomicReference<>();
    private volatile boolean stopped;

    public static boolean isInstalled() {
        AllowShareApkFrameworkOS4 current = ACTIVE.get();
        return current != null && !current.stopped;
    }

    @Override
    public void init() {
        registerHotReloadCleanup(() -> {
            stopped = true;
            ACTIVE.compareAndSet(this, null);
        });
        boolean hooked = hookExecute() | hookResolveActivity();
        if (hooked && !stopped) {
            ACTIVE.set(this);
        }
    }

    private boolean hookExecute() {
        try {
            Class<?> activityStarter = findClassIfExists("com.android.server.wm.ActivityStarter");
            if (activityStarter == null) return false;
            return findAndHookMethod(activityStarter, "execute", new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    safeFixRequest(param.getThisObject(), true);
                }
            }) != null;
        } catch (Throwable t) {
            XposedLog.d(TAG, "android", "Failed to hook ActivityStarter.execute: " + t.getMessage());
            return false;
        }
    }

    private boolean hookResolveActivity() {
        try {
            Class<?> requestClass = findClassIfExists("com.android.server.wm.ActivityStarter$Request");
            if (requestClass == null) return false;
            var handles = hookAllMethods(requestClass, "resolveActivity", new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    safeFixRequest(param.getThisObject(), false);
                }
            });
            return !handles.isEmpty();
        } catch (Throwable t) {
            XposedLog.d(TAG, "android", "Failed to hook ActivityStarter$Request.resolveActivity: " + t.getMessage());
            return false;
        }
    }

    private void safeFixRequest(Object receiver, boolean fromStarter) {
        if (stopped || !HomeLayoutNativeEndpointOS4.launcherShareRequested()) return;
        try {
            Object request = fromStarter ? getObjectField(receiver, "mRequest") : receiver;
            if (!shouldRepairRequest(request)) return;
            Intent intent = (Intent) getObjectField(request, "intent");
            setObjectField(request, "resolvedType", intent.getType());
            boolean clipAttached = ensureStreamClipData(intent);
            XposedLog.d(TAG, "android", "Restored launcher APK share resolvedType, clipAttached=" + clipAttached);
        } catch (Throwable t) {
            XposedLog.d(TAG, "android", "Failed to handle launcher APK share: " + t.getMessage());
        }
    }

    private static boolean shouldRepairRequest(Object request) {
        if (request == null || !TARGET_CALLER.equals(getObjectField(request, "callingPackage"))
            || getObjectField(request, "resolvedType") != null) {
            return false;
        }
        return getObjectField(request, "intent") instanceof Intent intent && isTargetIntent(intent);
    }

    private static boolean isTargetIntent(Intent intent) {
        return intent.getComponent() == null
            && intent.getPackage() == null
            && intent.getSelector() == null
            && APK_TYPE.equals(intent.getType())
            && isSendAction(intent.getAction());
    }

    private static boolean isSendAction(String action) {
        return Intent.ACTION_SEND.equals(action) || Intent.ACTION_SEND_MULTIPLE.equals(action);
    }

    private static boolean ensureStreamClipData(Intent intent) {
        if (!Intent.ACTION_SEND.equals(intent.getAction()) || intent.getClipData() != null
            || (intent.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) == 0) {
            return false;
        }
        Uri stream = readContentStreamUri(intent);
        if (stream == null) return false;
        intent.setClipData(ClipData.newRawUri(null, stream));
        return true;
    }

    private static Uri readContentStreamUri(Intent intent) {
        try {
            Uri stream = intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri.class);
            return stream != null && "content".equals(stream.getScheme()) ? stream : null;
        } catch (Throwable t) {
            XposedLog.d(TAG, "android", "Skipped launcher APK clipData restoration: " + t.getMessage());
            return null;
        }
    }
}
