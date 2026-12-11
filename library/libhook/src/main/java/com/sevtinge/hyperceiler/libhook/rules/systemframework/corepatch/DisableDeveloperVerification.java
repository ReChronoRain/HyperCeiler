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
package com.sevtinge.hyperceiler.libhook.rules.systemframework.corepatch;

import static com.sevtinge.hyperceiler.libhook.base.BaseHook.findClassIfExists;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.hookAllMethods;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.PackageTarget;
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System;

/**
 * Skip Android's developer verification during installation.
 *
 * <p>Port of the {@code disable_developer_verification} option introduced in
 * Core Patch N 1.1. The upstream implementation hooks the method that decides
 * whether a developer verification session must be started inside
 * {@code PackageInstallerSession} and forces the guard to {@code false}.
 *
 * <p>The relevant API only exists on recent Android releases, so the hook is
 * registered defensively and silently does nothing on older platforms.
 */
public class DisableDeveloperVerification extends CorePatchHelper {
    private static final String TAG = "DisableDeveloperVerification";

    private static final String KEY =
        "prefs_key_system_framework_core_patch_disable_developer_verification";

    public void init(PackageTarget lpparam) {
        // startDeveloperVerificationSession / isDeveloperVerificationNeeded
        // were introduced in Android 15 (API 35). Only try there.
        if (!System.isMoreAndroidVersion(35)) {
            return;
        }
        try {
            Class<?> installerSession = findClassIfExists(
                "com.android.server.pm.PackageInstallerSession", lpparam.getClassLoader());
            if (installerSession == null) {
                return;
            }
            // Return false for any "should/need start developer verification" guard.
            hookAllMethods(installerSession, "startDeveloperVerificationSession",
                new ReturnConstant(KEY, null));
        } catch (Throwable t) {
            XposedLog.e(TAG, "system", "hook failed, crash: " + t);
        }
    }
}
