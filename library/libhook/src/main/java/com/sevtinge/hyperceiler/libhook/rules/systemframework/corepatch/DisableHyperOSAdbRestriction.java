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
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.findMethodExactIfExists;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.hookMethod;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.PackageTarget;

/**
 * Disable HyperOS' extra restriction on apps installed through ADB.
 *
 * <p>Port of the {@code disable_hyperos_adb_install_restrictions} option added
 * in Core Patch N 1.1. Upstream hooks
 * {@code PackageManagerServiceImpl.verifyInstallFromShell(Context, int, String)}
 * and forces it to return {@code null}, which suppresses the block.
 */
public class DisableHyperOSAdbRestriction extends CorePatchHelper {
    private static final String TAG = "DisableHyperOSAdbRestriction";

    private static final String KEY =
        "prefs_key_system_framework_core_patch_disable_hyperos_adb";

    public void init(PackageTarget lpparam) {
        try {
            Class<?> impl = findClassIfExists(
                "com.android.server.pm.PackageManagerServiceImpl",
                lpparam.getClassLoader());
            if (impl == null) {
                return;
            }
            var method = findMethodExactIfExists(impl, "verifyInstallFromShell",
                "android.content.Context", int.class, "java.lang.String");
            if (method != null) {
                hookMethod(method, new ReturnConstant(KEY, null));
            }
        } catch (Throwable t) {
            XposedLog.e(TAG, "system", "hook failed, crash: " + t);
        }
    }
}
