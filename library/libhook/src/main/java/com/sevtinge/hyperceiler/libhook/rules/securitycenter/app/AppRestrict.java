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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.app;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class AppRestrict extends BaseHook {

    // com.android.htmlviewer hosts GET_DEVICE_INFO_SERVICE for Settings "My device" specs.
    private static final Set<String> PROTECTED_WIFI_PACKAGES =
            Collections.singleton("com.android.htmlviewer");

    Class<?> mAppManageUtils;
    private Class<?> mPackageUtilClass;
    private Class<?> mFirewallRuleClass;

    @Override
    public void init() {
        mPackageUtilClass = findClassIfExists("com.miui.networkassistant.utils.PackageUtil");
        mFirewallRuleClass = findClassIfExists("com.miui.networkassistant.model.FirewallRule");
        mAppManageUtils = findClassIfExists("com.miui.appmanager.AppManageUtils");

        if (mAppManageUtils == null) {
            XposedLog.e(TAG, getPackageName(), "Cannot find AppManageUtils class!");
        } else {
            Method[] mGetAppInfo = BaseHook.findMethodsByExactParameters(
                    mAppManageUtils,
                    ApplicationInfo.class,
                    Object.class,
                    PackageManager.class,
                    String.class,
                    int.class,
                    int.class
            );

            if (mGetAppInfo.length == 0) {
                XposedLog.e(TAG, getPackageName(), "Cannot find getAppInfo method!");
            } else {
                hookMethod(mGetAppInfo[0], new IMethodHook() {
                    @Override
                    public void after(HookParam param) {
                        if ((int) param.getArgs()[3] == 128 && (int) param.getArgs()[4] == 0) {
                            ApplicationInfo appInfo = (ApplicationInfo) param.getResult();
                            if (appInfo != null && !PROTECTED_WIFI_PACKAGES.contains(appInfo.packageName)) {
                                appInfo.flags &= ~ApplicationInfo.FLAG_SYSTEM;
                                param.setResult(appInfo);
                            }
                        }
                    }
                });
            }
        }

        findAndHookMethod("com.miui.networkassistant.ui.fragment.ShowAppDetailFragment", "initFirewallData", new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object mAppInfo = BaseHook.getObjectField(param.getThisObject(), "mAppInfo");
                if (mAppInfo == null) return;
                String realPkg = getRealPackageName(extractPackageName(mAppInfo));
                if (PROTECTED_WIFI_PACKAGES.contains(realPkg)) return;
                BaseHook.setBooleanField(mAppInfo, "isSystemApp", false);
            }
        });

        hookAllMethods("com.miui.networkassistant.service.FirewallService", "setSystemAppWifiRuleAllow", new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.setResult(null);
                Object[] args = param.getArgs();
                if (args == null || args.length == 0 || !(args[0] instanceof Map<?, ?> wifiMap)) {
                    return;
                }
                restoreProtectedWifiRules(param.getThisObject(), wifiMap);
            }
        });
    }

    private String extractPackageName(Object appInfo) {
        try {
            Object pkg = BaseHook.getObjectField(appInfo, "packageName");
            return pkg != null ? pkg.toString() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private String getRealPackageName(String rawPackageName) {
        if (rawPackageName == null) return null;
        if (mPackageUtilClass != null) {
            try {
                Object realPkg = BaseHook.callStaticMethod(mPackageUtilClass, "getRealPackageName", rawPackageName);
                if (realPkg instanceof String resolved) {
                    return resolved;
                }
            } catch (Throwable ignored) {
            }
        }
        int splitIndex = rawPackageName.indexOf("&#");
        return splitIndex >= 0 ? rawPackageName.substring(0, splitIndex) : rawPackageName;
    }

    private Object getFirewallRuleAllow() {
        if (mFirewallRuleClass == null) return null;
        try {
            return BaseHook.getStaticObjectField(mFirewallRuleClass, "Allow");
        } catch (Throwable t) {
            XposedLog.e(TAG, getPackageName(), "Failed to resolve FirewallRule.Allow", t);
            return null;
        }
    }

    private void restoreProtectedWifiRules(Object firewallService, Map<?, ?> wifiMap) {
        List<String> keysToRemove = new ArrayList<>();
        List<String> pkgsToAllow = new ArrayList<>();
        collectProtectedWifiEntries(wifiMap, keysToRemove, pkgsToAllow);
        if (keysToRemove.isEmpty()) return;

        try {
            applyProtectedWifiRestore(firewallService, keysToRemove, pkgsToAllow);
        } catch (Throwable t) {
            XposedLog.e(TAG, getPackageName(), "Failed to restore protected Wi-Fi rules", t);
        }
    }

    private void collectProtectedWifiEntries(Map<?, ?> wifiMap, List<String> keysToRemove, List<String> pkgsToAllow) {
        for (Map.Entry<?, ?> entry : wifiMap.entrySet()) {
            if (!(entry.getKey() instanceof String rawKey)) continue;
            if (!"Restrict".equals(String.valueOf(entry.getValue()))) continue;
            String realPkg = getRealPackageName(rawKey);
            if (!PROTECTED_WIFI_PACKAGES.contains(realPkg)) continue;
            keysToRemove.add(rawKey);
            pkgsToAllow.add(realPkg);
        }
    }

    private void applyProtectedWifiRestore(Object firewallService, List<String> keysToRemove, List<String> pkgsToAllow) {
        Object firewall = BaseHook.getObjectField(firewallService, "mFirewall");
        Object allowRule = getFirewallRuleAllow();
        if (firewall != null && allowRule != null) {
            for (String pkg : pkgsToAllow) {
                BaseHook.callMethod(firewall, "setWifiRule", pkg, allowRule);
            }
        }
        Object wifiConfig = BaseHook.getObjectField(firewallService, "mWifiFirewallConfig");
        if (wifiConfig != null) {
            for (String rawKey : keysToRemove) {
                BaseHook.callMethod(wifiConfig, "remove", rawKey);
            }
        }
        BaseHook.callMethod(firewallService, "saveRuleDataDelay");
    }
}
