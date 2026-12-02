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
package com.sevtinge.hyperceiler.libhook.rules.carlink;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.matchers.ClassMatcher;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class AddExperienceApps extends BaseHook {
    private static final String PREF_MODE_4 = "prefs_key_carlink_experience_apps_mode_4";
    private static final String PREF_MODE_6 = "prefs_key_carlink_experience_apps";
    private static final String PREF_MODE_7 = "prefs_key_carlink_experience_apps_mode_7";

    private Method mBuildAppLists;
    private Constructor<?> mAppWhiteItemConstructor;
    private Method mGetPackageName;
    private Method mSetAppMode;

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        Class<?> appManagerClass = requiredMember("AppManagerClass", bridge ->
            bridge.findClass(FindClass.create()
                .matcher(ClassMatcher.create()
                    .usingStrings("getExperiencePackageList = ")
                )).singleOrNull()
        );
        mBuildAppLists = findMethodExactIfExists(appManagerClass, "v0", List.class);

        Class<?> appWhiteItemClass = requiredMember("AppWhiteItemClass", bridge ->
            bridge.findClass(FindClass.create()
                .matcher(ClassMatcher.create()
                    .usingStrings("AppWhiteItem{packageName=")
                )).singleOrNull()
        );
        mAppWhiteItemConstructor = findConstructorExact(
            appWhiteItemClass,
            String.class,
            long.class,
            String.class,
            int.class,
            String.class,
            int.class,
            int.class
        );
        mGetPackageName = findMethodExactIfExists(appWhiteItemClass, "getPackageName");
        mSetAppMode = findMethodExactIfExists(appWhiteItemClass, "setAppMode", int.class);
        if (mBuildAppLists == null || mGetPackageName == null || mSetAppMode == null) {
            throw new IllegalStateException("Required CarWith appMode methods were not found");
        }
        return true;
    }

    @Override
    public void init() {
        hookMethod(mBuildAppLists, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Map<String, Integer> overrides = getAppModeOverrides();
                Object[] args = param.getArgs();
                if (overrides.isEmpty()
                    || args == null
                    || args.length == 0
                    || !(args[0] instanceof List<?> appList)) {
                    return;
                }

                List<Object> merged = new ArrayList<>(appList);
                for (Map.Entry<String, Integer> entry : overrides.entrySet()) {
                    String packageName = entry.getKey();
                    int appMode = entry.getValue();
                    Object existingItem = findByPackageName(merged, packageName);
                    if (existingItem != null) {
                        setAppMode(existingItem, appMode);
                    } else {
                        merged.add(createAppWhiteItem(packageName, appMode));
                    }
                }
                args[0] = merged;
            }
        });
    }

    private Map<String, Integer> getAppModeOverrides() {
        Map<String, Integer> overrides = new LinkedHashMap<>();
        addSelectedApps(overrides, PREF_MODE_4, 4);
        addSelectedApps(overrides, PREF_MODE_6, 6);
        addSelectedApps(overrides, PREF_MODE_7, 7);
        return overrides;
    }

    private void addSelectedApps(Map<String, Integer> overrides, String prefKey, int appMode) {
        Set<String> packages = PrefsBridge.getStringSet(prefKey);
        if (packages == null) {
            return;
        }
        for (String packageName : packages) {
            overrides.put(packageName, appMode);
        }
    }

    private Object findByPackageName(List<Object> appList, String packageName) {
        for (Object item : appList) {
            if (item == null) {
                continue;
            }
            try {
                if (packageName.equals(mGetPackageName.invoke(item))) {
                    return item;
                }
            } catch (ReflectiveOperationException e) {
                XposedLog.w(TAG, "Unable to read CarWith app package name", e);
                return null;
            }
        }
        return null;
    }

    private void setAppMode(Object item, int appMode) {
        try {
            mSetAppMode.invoke(item, appMode);
        } catch (ReflectiveOperationException e) {
            XposedLog.w(TAG, "Unable to change CarWith appMode", e);
        }
    }

    private Object createAppWhiteItem(String packageName, int appMode) {
        try {
            return mAppWhiteItemConstructor.newInstance(
                packageName,
                0L,
                "other",
                2,
                packageName,
                appMode,
                0
            );
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to create CarWith AppWhiteItem", e);
        }
    }

}
