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

import static com.sevtinge.hyperceiler.libhook.base.BaseHook.callMethod;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.getObjectField;

import android.content.pm.ApplicationInfo;

import com.sevtinge.hyperceiler.common.log.XposedLog;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Helper implementing the "previous signature" fallback added in Core Patch N 1.1.
 *
 * <p>When {@code doesSignatureMatchForPermissions} reports a mismatch, the plain
 * instal l check compares only the parsed package passed in. That breaks the
 * "use previous installed signature" option for apps that declare private
 * permissions. This helper looks up the actually installed package through
 * {@code InstallPackageHelper.mPm -> snapshotComputer() -> getPackageStateInternal()
 * -> getAndroidPackage()} and lets the caller re-run the original comparison
 * against it.
 */
final class InstalledSignatureLookup {
    private static final String TAG = "InstalledSignatureLookup";

    private final Field pmField;
    private final Method snapshotComputerMethod;
    private final Method getPackageStateMethod;
    private final Method getAndroidPackageMethod;

    private InstalledSignatureLookup(Field pmField, Method snapshotComputerMethod,
                                     Method getPackageStateMethod, Method getAndroidPackageMethod) {
        this.pmField = pmField;
        this.snapshotComputerMethod = snapshotComputerMethod;
        this.getPackageStateMethod = getPackageStateMethod;
        this.getAndroidPackageMethod = getAndroidPackageMethod;
    }

    /**
     * Build a lookup for the given InstallPackageHelper class, or null if unavailable.
     *
     * <p>Reflection is required here because every target is a hidden framework
     * API; this is the standard pattern used throughout Xposed modules.
     */
    @SuppressWarnings("PMD.AvoidAccessibilityAlteration")
    static InstalledSignatureLookup create(Class<?> installPackageHelperClazz) {
        try {
            Field pmField = installPackageHelperClazz.getDeclaredField("mPm");
            pmField.setAccessible(true);
            Class<?> pmClazz = pmField.getType();

            Method snapshotComputer = firstNoArgMethod(pmClazz, "snapshotComputer");
            if (snapshotComputer == null) return null;
            snapshotComputer.setAccessible(true);

            Class<?> computerClazz = snapshotComputer.getReturnType();
            Method getPackageState = null;
            for (Method m : computerClazz.getDeclaredMethods()) {
                if (m.getName().equals("getPackageStateInternal")
                    && m.getParameterCount() == 1
                    && m.getParameterTypes()[0] == String.class) {
                    getPackageState = m;
                    break;
                }
            }
            if (getPackageState == null) return null;
            getPackageState.setAccessible(true);

            Class<?> packageStateClazz = getPackageState.getReturnType();
            Method getAndroidPackage = null;
            for (Method m : packageStateClazz.getMethods()) {
                if (m.getName().equals("getAndroidPackage") && m.getParameterCount() == 0) {
                    getAndroidPackage = m;
                    break;
                }
            }
            if (getAndroidPackage == null) return null;
            getAndroidPackage.setAccessible(true);

            return new InstalledSignatureLookup(pmField, snapshotComputer,
                getPackageState, getAndroidPackage);
        } catch (Throwable t) {
            XposedLog.w(TAG, "system", "installed package lookup is unavailable: " + t);
            return null;
        }
    }

    private static Method firstNoArgMethod(Class<?> clazz, String name) {
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == 0) return m;
        }
        return null;
    }

    /** Return the installed AndroidPackage for packageName, or null if not found. */
    Object find(Object helper, String packageName) {
        try {
            Object pm = pmField.get(helper);
            Object computer = snapshotComputerMethod.invoke(pm);
            Object state = getPackageStateMethod.invoke(computer, packageName);
            return state == null ? null : getAndroidPackageMethod.invoke(state);
        } catch (Throwable t) {
            XposedLog.w(TAG, "system", "failed to find the installed package " + packageName + ": " + t);
            return null;
        }
    }
}
