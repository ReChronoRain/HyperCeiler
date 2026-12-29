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

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class PreferPhoneMap extends BaseHook {
    private Method mGetInstalledMapApps;
    private Method mStartActivity;

    private static String toPhoneMapPackage(String packageName) {
        return switch (packageName) {
            case "com.autonavi.amapauto" -> "com.autonavi.minimap";
            case "com.baidu.mapauto", "com.baidu.naviauto" -> "com.baidu.BaiduMap";
            case "com.tencent.wecarnavi" -> "com.tencent.map";
            default -> packageName;
        };
    }

    private static boolean isPackageInstalled(Context context, String packageName) {
        try {
            context.getPackageManager().getApplicationInfo(packageName, 0);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        Class<?> recentAppUtilClass = requiredMember("RecentAppUtilClass", bridge ->
            bridge.findClass(FindClass.create()
                .matcher(ClassMatcher.create()
                    .usingStrings("getSupportMediaPkg")
                )).singleOrNull()
        );
        mGetInstalledMapApps = findMethodExactIfExists(recentAppUtilClass, "f", Context.class);
        if (mGetInstalledMapApps == null) {
            throw new IllegalStateException("CarWith map list method was not found");
        }
        mStartActivity = requiredMember("StartActivity", bridge ->
            bridge.findMethod(FindMethod.create()
                .matcher(MethodMatcher.create()
                    .usingStrings(
                        "startActivity activity success",
                        "startActivity fullscreen and start BaiduMap"
                    )
                    .returnType(void.class)
                    .paramCount(7)
                )).singleOrNull()
        );
        return true;
    }

    @Override
    public void init() {
        hookMethod(mGetInstalledMapApps, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Object[] args = param.getArgs();
                if (args == null
                    || args.length == 0
                    || !(args[0] instanceof Context context)
                    || !(param.getResult() instanceof ArrayList<?> resultList)) {
                    return;
                }

                if (resultList.size() < 2) return;
                // Installed apps may be excluded from this particular set of routes.
                // Cache installation checks only within the current host query.
                HashMap<String, Boolean> candidates = new HashMap<>();
                for (Object item : resultList) {
                    if (!(item instanceof String name)) return;
                    candidates.put(name, null);
                }

                ArrayList<Object> filtered = null;
                for (int i = 0; i < resultList.size(); i++) {
                    String name = (String) resultList.get(i);
                    String phone = toPhoneMapPackage(name);
                    if (!phone.equals(name) && candidates.containsKey(phone)
                        && candidates.computeIfAbsent(phone, key -> isPackageInstalled(context, key))) {
                        if (filtered == null) {
                            filtered = new ArrayList<>(resultList.size() - 1);
                            filtered.addAll(resultList.subList(0, i));
                        }
                    } else if (filtered != null) {
                        filtered.add(name);
                    }
                }
                if (filtered != null) param.setResult(filtered);
            }
        });

        hookMethod(mStartActivity, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object[] args = param.getArgs();
                if (args == null
                    || args.length <= 3
                    || !(args[0] instanceof Context context)
                    || !(args[3] instanceof String packageName)) {
                    return;
                }
                String phonePackage = toPhoneMapPackage(packageName);
                if (!packageName.equals(phonePackage) && isPackageInstalled(context, phonePackage)) {
                    XposedLog.d(TAG, "Redirect map app: " + packageName + " -> " + phonePackage);
                    args[3] = phonePackage;
                }
            }
        });
    }
}
