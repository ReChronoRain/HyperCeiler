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

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.PackageTarget;

/**
 * Allow installing APKs whose minSdkVersion is higher than the device's SDK.
 *
 * <p>Port of the {@code bypass_min_sdk} option introduced in Core Patch N 1.1.
 * Upstream hooks every {@code computeMinSdkVersion} overload whose signature
 * is {@code (Integer, String, Integer)} and, when the package name argument is
 * {@code null}, forces the computed value down to the device SDK.
 */
public class BypassMinSdk extends CorePatchHelper {
    private static final String TAG = "BypassMinSdk";

    private static final String KEY =
        "prefs_key_system_framework_core_patch_bypass_min_sdk";

    public void init(PackageTarget lpparam) {
        try {
            Class<?> parsingPackageUtils = findClassIfExists(
                "com.android.server.pm.parsing.pkg.ParsingPackageUtils",
                lpparam.getClassLoader());
            Class<?> frameworkParsingPackageUtils = findClassIfExists(
                "com.android.server.pm.pkg.parsing.ParsingPackageUtils",
                lpparam.getClassLoader());

            hookCompute(parsingPackageUtils);
            hookCompute(frameworkParsingPackageUtils);
        } catch (Throwable t) {
            XposedLog.e(TAG, "system", "hook failed, crash: " + t);
        }
    }

    private void hookCompute(Class<?> clazz) {
        if (clazz == null) {
            return;
        }
        for (java.lang.reflect.Method method : clazz.getDeclaredMethods()) {
            if (!method.getName().equals("computeMinSdkVersion")) {
                continue;
            }
            Class<?>[] types = method.getParameterTypes();
            if (types.length != 3
                || !types[0].equals(Integer.class)
                || !types[1].equals(String.class)
                || !types[2].equals(Integer.class)) {
                continue;
            }
            com.sevtinge.hyperceiler.libhook.base.BaseHook.hookMethod(method,
                new MinSdkHook(KEY));
        }
    }

    private static class MinSdkHook implements io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook {
        private final String key;

        MinSdkHook(String key) {
            this.key = key;
        }

        @Override
        public void before(io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam param) {
            if (!isFeatureEnabled(key, false)) {
                return;
            }
            Object[] args = param.getArgs();
            if (args == null || args.length < 3) {
                return;
            }
            // Upstream condition: package name (arg 1) is null and requested
            // minSdk (arg 0) is greater than device SDK (arg 2).
            if (args[1] == null && args[0] instanceof Integer && args[2] instanceof Integer
                && (Integer) args[0] > (Integer) args[2]) {
                args[0] = args[2];
            }
        }
    }
}
