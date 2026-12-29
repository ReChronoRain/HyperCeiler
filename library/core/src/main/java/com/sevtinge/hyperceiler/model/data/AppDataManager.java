package com.sevtinge.hyperceiler.model.data;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Parcelable;

import com.sevtinge.hyperceiler.common.log.AndroidLog;
import com.sevtinge.hyperceiler.sub.SubPickerActivity;
import com.sevtinge.hyperceiler.utils.PackagesUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

public class AppDataManager {

    private static final String TAG = "AppDataManager";

    public List<AppData> getAppInfo(int modeSelection) {
        try {
            return switch (modeSelection) {
                case SubPickerActivity.LAUNCHER_MODE,
                     SubPickerActivity.LAUNCHER_PICK_MODE,
                     SubPickerActivity.INPUT_MODE -> getLauncherApps();
                case SubPickerActivity.APP_OPEN_MODE -> getOpenWithApps();
                case SubPickerActivity.PROCESS_TEXT_MODE -> getProcessTextApps();
                case SubPickerActivity.IME_MODE -> getInputMethodApps();
                case SubPickerActivity.ALL_APPS_MODE,
                     SubPickerActivity.SCOPE_MODE,
                     SubPickerActivity.CALLBACK_MODE -> getAllApps();
                default -> new ArrayList<>();
            };
        } catch (Exception e) {
            AndroidLog.e(TAG, "getAppInfo failed for mode " + modeSelection, e);
            return new ArrayList<>();
        }
    }

    // Both pickers sort the final AppData labels. Loading labels inside a second
    // comparator would repeat package manager work for every comparison.
    private static List<Parcelable> uniqueActivities(List<ResolveInfo> activities) {
        var seen = new HashSet<String>();
        List<Parcelable> results = new ArrayList<>();
        for (ResolveInfo info : activities) {
            if (info.activityInfo == null || info.activityInfo.applicationInfo == null) continue;
            if (seen.add(info.activityInfo.applicationInfo.packageName)) results.add(info);
        }
        return results;
    }

    private List<AppData> getLauncherApps() {
        return PackagesUtils.getPackagesByCode(new PackagesUtils.IPackageCode() {
            @Override
            public List<Parcelable> getPackageCodeList(PackageManager pm) {
                Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                return uniqueActivities(pm.queryIntentActivities(intent, PackageManager.MATCH_ALL));
            }
        });
    }

    private List<AppData> getOpenWithApps() {
        try {
            return PackagesUtils.getOpenWithApps();
        } catch (Exception e) {
            AndroidLog.e(TAG, "getOpenWithApps failed", e);
            return new ArrayList<>();
        }
    }

    private List<AppData> getProcessTextApps() {
        return PackagesUtils.getPackagesByCode(new PackagesUtils.IPackageCode() {
            @Override
            public List<Parcelable> getPackageCodeList(PackageManager pm) {
                Intent intent = new Intent()
                    .setAction(Intent.ACTION_PROCESS_TEXT)
                    .setType("text/plain");
                intent.putExtra("HyperCeiler", true);

                return uniqueActivities(pm.queryIntentActivities(intent,
                    PackageManager.GET_ACTIVITIES | PackageManager.MATCH_DEFAULT_ONLY));
            }
        });
    }

    private List<AppData> getAllApps() {
        return PackagesUtils.getPackagesByCode(new PackagesUtils.IPackageCode() {
            @Override
            public List<Parcelable> getPackageCodeList(PackageManager pm) {
                var seen = new HashSet<String>();
                List<Parcelable> apps = new ArrayList<>();
                for (ApplicationInfo app : pm.getInstalledApplications(0)) {
                    if (seen.add(app.packageName)) apps.add(app);
                }
                return apps;
            }
        });
    }

    private List<AppData> getInputMethodApps() {
        return PackagesUtils.getPackagesByCode(new PackagesUtils.IPackageCode() {
            @Override
            public List<Parcelable> getPackageCodeList(PackageManager pm) {
                Intent intent = new Intent("android.view.InputMethod");
                List<ResolveInfo> resolveInfos = pm.queryIntentServices(
                    intent, PackageManager.MATCH_ALL | PackageManager.MATCH_DISABLED_COMPONENTS);

                var seen = new HashSet<String>();
                List<Parcelable> appInfoList = new ArrayList<>();
                for (ResolveInfo resolveInfo : resolveInfos) {
                    if (resolveInfo.serviceInfo == null || resolveInfo.serviceInfo.applicationInfo == null) {
                        continue;
                    }

                    ApplicationInfo appInfo = resolveInfo.serviceInfo.applicationInfo;
                    if (seen.add(appInfo.packageName)) appInfoList.add(appInfo);
                }
                return appInfoList;
            }
        });
    }
}
