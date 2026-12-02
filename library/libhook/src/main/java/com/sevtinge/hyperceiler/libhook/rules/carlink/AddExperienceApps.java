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

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class AddExperienceApps extends BaseHook {
    private static final String PREF_SELECTED_APPS = "prefs_key_carlink_experience_apps";

    private Method mGetExperiencePackageList;
    private Method mGetSupportedAppList;

    private static boolean containsPackage(List<ApplicationInfo> apps, String packageName) {
        for (ApplicationInfo app : apps) {
            if (app != null && packageName.equals(app.packageName)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        mGetExperiencePackageList = requiredMember("ExperiencePackageList", bridge ->
            bridge.findMethod(FindMethod.create()
                .matcher(MethodMatcher.create()
                    .usingStrings("getExperiencePackageList = ")
                    .returnType(CopyOnWriteArrayList.class)
                    .paramCount(1)
                )).singleOrNull()
        );
        mGetSupportedAppList = requiredMember("SupportedAppList", bridge ->
            bridge.findMethod(FindMethod.create()
                .matcher(MethodMatcher.create()
                    .usingStrings("getThirdSupportAppList", "com.baidu.carlife.xiaomi")
                    .returnType(ArrayList.class)
                    .paramCount(1)
                )).singleOrNull()
        );
        return true;
    }

    @Override
    public void init() {
        hookMethod(mGetExperiencePackageList, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Set<String> selectedApps = getSelectedApps();
                if (selectedApps.isEmpty() || !(param.getResult() instanceof List<?> resultList)) {
                    return;
                }

                @SuppressWarnings("unchecked")
                CopyOnWriteArrayList<String> merged = new CopyOnWriteArrayList<>((List<String>) resultList);
                for (String packageName : selectedApps) {
                    if (!merged.contains(packageName)) {
                        merged.add(packageName);
                    }
                }
                if (merged.size() != resultList.size()) {
                    param.setResult(merged);
                }
            }
        });

        hookMethod(mGetSupportedAppList, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Set<String> selectedApps = getSelectedApps();
                Object[] args = param.getArgs();
                if (selectedApps.isEmpty()
                    || args == null
                    || args.length == 0
                    || !(args[0] instanceof Context context)
                    || !(param.getResult() instanceof ArrayList<?> resultList)) {
                    return;
                }

                @SuppressWarnings("unchecked")
                ArrayList<ApplicationInfo> merged = new ArrayList<>((ArrayList<ApplicationInfo>) resultList);
                PackageManager packageManager = context.getPackageManager();
                boolean changed = false;
                for (String packageName : selectedApps) {
                    if (containsPackage(merged, packageName)) {
                        continue;
                    }
                    try {
                        merged.add(packageManager.getApplicationInfo(packageName, 0));
                        changed = true;
                    } catch (PackageManager.NameNotFoundException | SecurityException ignored) {
                        XposedLog.w(TAG, "Unable to resolve selected app: " + packageName);
                    }
                }
                if (changed) {
                    param.setResult(merged);
                }
            }
        });
    }

    private Set<String> getSelectedApps() {
        Set<String> selectedApps = PrefsBridge.getStringSet(PREF_SELECTED_APPS);
        return selectedApps == null ? Collections.emptySet() : selectedApps;
    }
}
