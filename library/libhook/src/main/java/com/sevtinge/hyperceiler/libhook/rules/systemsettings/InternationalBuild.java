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
package com.sevtinge.hyperceiler.libhook.rules.systemsettings;

import android.os.Build;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Spoofs international build state in Settings.
 */
public class InternationalBuild extends BaseHook {
    private static final String BUILD_CLASS = "miui.os.Build";
    private static final String FIELD_IS_INTERNATIONAL = "IS_INTERNATIONAL_BUILD";
    private static final String METHOD_IS_INTERNATIONAL = "isInternationalBuild";
    private static final int ART_FINAL_STATIC_BLOCK_SDK = 37;
    private static final String[] WRAPPER_CLASSES = {
        "miui.cloud.util.BuildUtil",
        "com.android.settings.bluetooth.MiuiBTUtils",
        "com.android.settings.SetUpNewFingerprintInternalActivity$SetUpNewFingerprintFragment"
    };

    @Override
    public void init() {
        Class<?> buildClass = findClassIfExists(BUILD_CLASS);
        Field field = buildClass != null ? findFieldIfExists(buildClass, FIELD_IS_INTERNATIONAL) : null;
        if (field == null) {
            hookWrapperGetters();
            return;
        }
        boolean blockedByArt = Build.VERSION.SDK_INT >= ART_FINAL_STATIC_BLOCK_SDK
            && Modifier.isFinal(field.getModifiers());
        if (blockedByArt) {
            XposedLog.w(TAG, getPackageName(),
                "ART 17 blocks mutating static final " + BUILD_CLASS + "." + FIELD_IS_INTERNATIONAL
                    + "; hooking wrapper getters only");
            hookWrapperGetters();
            return;
        }
        try {
            setStaticBooleanField(buildClass, FIELD_IS_INTERNATIONAL, true);
        } catch (Throwable t) {
            XposedLog.w(TAG, getPackageName(),
                "Failed to mutate " + BUILD_CLASS + "." + FIELD_IS_INTERNATIONAL + ": " + t.getMessage());
            hookWrapperGetters();
        }
    }

    private void hookWrapperGetters() {
        for (String className : WRAPPER_CLASSES) {
            Class<?> clazz = findClassIfExists(className);
            if (clazz != null && findMethodExactIfExists(clazz, METHOD_IS_INTERNATIONAL) != null) {
                findAndHookMethod(clazz, METHOD_IS_INTERNATIONAL, returnConstant(true));
            }
        }
    }
}
