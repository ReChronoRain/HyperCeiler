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

import static com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.getModuleRes;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion;
import static io.github.lingqiqi5211.ezhooktool.core.ClassUtils.loadClassOrNull;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityManager;
import android.widget.Toast;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.R;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import java.util.List;
import java.util.Set;

public class QuickManagerAccessibilityPermission extends BaseHook {
    private static final String MIUI_ACCESSIBILITY = "com.android.settings.accessibility.MiuiAccessibilitySettingsActivity";
    private static final String PREF_WHITELIST_KEY = "system_settings_permission_accessibility_whitelist";

    private boolean tryAutoGrantAccessibility(
            Activity activity,
            String packageName,
            String accessibilityService,
            String appName
    ) {
        Set<String> whitelist = PrefsBridge.getStringSet(PREF_WHITELIST_KEY);
        if (whitelist == null || !whitelist.contains(packageName)) {
            return false;
        }
        try {
            ComponentName targetComponent = new ComponentName(packageName, accessibilityService);
            ContentResolver resolver = activity.getContentResolver();
            String enabledServices = Settings.Secure.getString(
                    resolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            );

            StringBuilder updated = new StringBuilder();
            if (!TextUtils.isEmpty(enabledServices)) {
                for (String token : enabledServices.split(":")) {
                    if (TextUtils.isEmpty(token)) continue;
                    ComponentName existing = ComponentName.unflattenFromString(token);
                    if (targetComponent.equals(existing)) {
                        // Already enabled; fall through to settings page so user can inspect or disable it.
                        return false;
                    }
                    if (updated.length() > 0) {
                        updated.append(':');
                    }
                    updated.append(token);
                }
            }
            if (updated.length() > 0) {
                updated.append(':');
            }
            updated.append(targetComponent.flattenToString());

            boolean saved = Settings.Secure.putString(
                    resolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    updated.toString()
            );
            if (!saved) {
                return false;
            }
            Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1);

            String toastText;
            try {
                toastText = getModuleRes(activity).getString(R.string.accessibility_direct_granted, appName);
            } catch (Throwable ignored) {
                toastText = appName;
            }
            Toast.makeText(activity.getApplicationContext(), toastText, Toast.LENGTH_SHORT).show();
            activity.finish();
            return true;
        } catch (Throwable t) {
            XposedLog.w(TAG, getPackageName(), "Direct accessibility grant failed for " + packageName, t);
            return false;
        }
    }

    // 澎湃 OS 4 由设置自己的详情入口校验服务和设备策略，用户仍在系统页面手动操作。
    private boolean handleSystemDetails(Activity activity, boolean recreated) {
        if (!MIUI_ACCESSIBILITY.equals(activity.getClass().getName())) return false;
        if (recreated) return true;
        String caller = activity.getLaunchedFromPackage();
        if (TextUtils.isEmpty(caller) || caller.equals(activity.getPackageName())) return true;

        // 不改变原有名单逻辑，也不将新获取的来源用于授予权限。
        Set<String> whitelist = PrefsBridge.getStringSet(PREF_WHITELIST_KEY);
        if (whitelist != null && whitelist.contains(caller)) return false;

        ServiceInfo service = findSingleService(activity, caller);
        if (service == null) return true;
        ComponentName component = new ComponentName(caller, service.name);
        Intent details = new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
            .setPackage(activity.getPackageName())
            .putExtra(Intent.EXTRA_COMPONENT_NAME, component.flattenToString())
            .putExtra(":settings:show_fragment_title", service.loadLabel(activity.getPackageManager()).toString());

        postSystemDetails(activity, details);
        return true;
    }

    private void postSystemDetails(Activity activity, Intent details) {
        // 等待小米设置完成自身的入口检查，返回或重建页面时不重复跳转。
        activity.getWindow().getDecorView().post(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            try {
                activity.startActivity(details);
            } catch (ActivityNotFoundException | SecurityException e) {
                XposedLog.w(TAG, activity.getPackageName(), "系统未提供可用的服务详情页，保留无障碍总页", e);
            }
        });
    }

    private static ServiceInfo findSingleService(Activity activity, String caller) {
        int uid = activity.getLaunchedFromUid();
        if (uid < 0) return null;
        AccessibilityManager manager = activity.getSystemService(AccessibilityManager.class);
        if (manager == null) return null;
        ServiceInfo match = null;
        for (AccessibilityServiceInfo item : manager.getInstalledAccessibilityServiceList()) {
            if (item.getResolveInfo() == null) continue;
            ServiceInfo info = item.getResolveInfo().serviceInfo;
            if (info == null || !caller.equals(info.packageName)) continue;
            // 多服务应用留在系统列表供用户选择，拒绝跨用户或不匹配的组件。
            if (match != null || info.applicationInfo == null || info.applicationInfo.uid != uid) return null;
            match = info;
        }
        return match;
    }

    @Override
    public void init() {
        boolean systemDetails = Build.VERSION.SDK_INT >= 37 && isHyperOSVersion(4f);
        findAndHookMethod("com.android.settings.SettingsActivity", "onCreate", Bundle.class, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                try {
                    Activity activity = (Activity) param.getThisObject();
                    Intent intent = activity.getIntent();
                    if (intent == null) {
                        return;
                    }
                    String action = intent.getAction();
                    if (Settings.ACTION_ACCESSIBILITY_SETTINGS.equals(action)) {
                        if (systemDetails && handleSystemDetails(activity, param.getArgs()[0] != null)) return;
                        // 获取打开此 Activity 的应用包名
                        String packageName = (String) getObjectField(intent, "mSenderPackageName");
                        if (packageName == null) {
                            return;
                        }

                        String accessibilityService = null;
                        String summary = null;

                        PackageManager packageManager = activity.getPackageManager();
                        AccessibilityManager accessibilityManager = (AccessibilityManager) callStaticMethod(AccessibilityManager.class, "getInstance", new Class[]{Context.class}, activity);
                        // 遍历无障碍服务列表，直到与之相同的包名
                        List<AccessibilityServiceInfo> installedAccessibilityServiceList = accessibilityManager.getInstalledAccessibilityServiceList();
                        for (AccessibilityServiceInfo accessibilityServiceInfo : installedAccessibilityServiceList) {
                            if (accessibilityServiceInfo.getResolveInfo() == null) continue;
                            ServiceInfo serviceInfo = accessibilityServiceInfo.getResolveInfo().serviceInfo;
                            if (serviceInfo != null && packageName.equals(serviceInfo.packageName)) {
                                accessibilityService = serviceInfo.name;
                                // 获取简介
                                summary = accessibilityServiceInfo.loadDescription(packageManager);
                            }
                        }

                        // 获取应用名称
                        String appName = packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString();

                        if (accessibilityService == null) {
                            XposedLog.e(TAG, getPackageName(), "Has no accessibility services.");
                            return;
                        }

                        XposedLog.i(TAG, getPackageName(), "Accessibility services is " + accessibilityService);

                        if (tryAutoGrantAccessibility(activity, packageName, accessibilityService, appName)) {
                            return;
                        }

                        Intent intentOpenSub = new Intent(activity, loadClassOrNull("com.android.settings.SubSettings", getClassLoader()));
                        intentOpenSub.setAction("android.intent.action.MAIN");
                        intentOpenSub.putExtra(":settings:show_fragment_title", appName);
                        intentOpenSub.putExtra(":settings:source_metrics", 0);
                        intentOpenSub.putExtra(":settings:show_fragment_title_resid", -1);
                        intentOpenSub.putExtra(":settings:show_fragment", "com.android.settings.accessibility.VolumeShortcutToggleAccessibilityServicePreferenceFragment");
                        Bundle bundle1 = new Bundle();
                        ComponentName componentName = new ComponentName(packageName, accessibilityService);
                        bundle1.putParcelable("component_name", componentName);
                        bundle1.putString("package", packageName);
                        bundle1.putString("preference_key", packageName + "/" + accessibilityService);
                        bundle1.putString("summary", summary);
                        intentOpenSub.putExtra(":settings:show_fragment_args", bundle1);
                        activity.startActivity(intentOpenSub);
                    }
                } catch (PackageManager.NameNotFoundException e) {
                    XposedLog.e(TAG, getPackageName(), "Failed to resolve accessibility target app", e);
                }
            }
        });
    }
}
