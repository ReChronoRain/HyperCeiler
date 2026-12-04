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

import static com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.getModuleRes;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.res.Resources;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.widget.Toast;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.R;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class AppDetails extends BaseHook {

    private Class<?> mAmAppInfoCls;
    private Class<?> mFragmentCls;
    private volatile WeakReference<Object> mSupportFragmentRef = new WeakReference<>(null);
    private volatile WeakReference<Activity> mLastActivityRef = new WeakReference<>(null);
    private volatile PackageInfo mLastPackageInfo;

    private final ConcurrentHashMap<Class<?>, Optional<Field>> mPackageInfoFieldCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Class<?>, Field> mPrefCategoryFieldCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Class<?>, String> mPrefManagerCtxMethodCache = new ConcurrentHashMap<>();
    private final Set<Method> mHookedAddPrefMethods = ConcurrentHashMap.newKeySet();
    private final Set<Class<?>> mHookedClickFragmentClasses = ConcurrentHashMap.newKeySet();
    private volatile Class<?> mTextPrefCls;

    @Override
    public void init() {
        initClasses();
        if (mAmAppInfoCls == null) {
            XposedLog.e(TAG, getPackageName(), "Cannot find activity class!");
            return;
        }

        if (!isOldMethodFound()) {
            hookAppDetailsActivity();
        }
    }

    private void initClasses() {
        mAmAppInfoCls = findClassIfExists("com.miui.appmanager.AMAppInfomationActivity");
        mFragmentCls = findClassIfExists("androidx.fragment.app.Fragment");

        if (mFragmentCls != null) {
            hookFragmentConstructor();
        }
    }

    private boolean isOldMethodFound() {
        for (Member method : mAmAppInfoCls.getDeclaredMethods()) {
            if (method.getName().equals("onLoadFinished")) {
                return true;
            }
        }
        return false;
    }

    private Field getPackageInfoField(Class<?> cls) {
        Optional<Field> cached = mPackageInfoFieldCache.get(cls);
        if (cached != null) {
            return cached.orElse(null);
        }
        Field found = com.sevtinge.hyperceiler.libhook.base.BaseHook.findFirstFieldByExactType(
            cls, PackageInfo.class);
        if (found != null) {
            found.setAccessible(true);
            mPackageInfoFieldCache.put(cls, Optional.of(found));
            return found;
        }
        mPackageInfoFieldCache.put(cls, Optional.empty());
        return null;
    }

    private void hookFragmentConstructor() {
        findAndHookConstructor(mFragmentCls, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object thiz = param.getThisObject();
                if (getPackageInfoField(thiz.getClass()) != null) {
                    mSupportFragmentRef = new WeakReference<>(thiz);
                }
            }
        });
    }

    private void hookAppDetailsActivity() {
        findAndHookMethod(mAmAppInfoCls, "onCreate", Bundle.class, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Handler handler = new Handler(Looper.getMainLooper());
                handler.post(() -> handleActivityCreated((Activity) param.getThisObject()));
            }
        });
    }

    private void handleActivityCreated(Activity act) {
        try {
            mLastActivityRef = new WeakReference<>(act);
            Object fragment = findFragment(act);
            if (fragment == null) {
                XposedLog.i(TAG, getPackageName(), "Unable to find fragment");
                return;
            }

            Resources modRes = getModuleRes(act);
            PackageInfo packageInfo = readPackageInfo(fragment);
            if (packageInfo == null) {
                XposedLog.i(TAG, getPackageName(),
                    "Unable to find field/class/method in SecurityCenter to hook");
                return;
            }
            mLastPackageInfo = packageInfo;

            Method addPrefMethod = getAddPreferenceMethod(fragment);
            if (addPrefMethod == null) {
                return;
            }

            hookAddPreferenceMethod(addPrefMethod);
            addCustomPreferences(addPrefMethod, fragment, packageInfo, modRes);
            hookPreferenceTreeClick(fragment);
        } catch (Throwable t) {
            XposedLog.w(TAG, getPackageName(), "handleActivityCreated error", t);
        }
    }

    private Object findFragment(Activity act) {
        Object contentFrag = act.getFragmentManager().findFragmentById(android.R.id.content);
        return contentFrag != null ? contentFrag : mSupportFragmentRef.get();
    }

    private PackageInfo readPackageInfo(Object fragment) throws IllegalAccessException {
        Field piField = getPackageInfoField(fragment.getClass());
        if (piField == null) {
            return null;
        }
        return (PackageInfo) piField.get(fragment);
    }

    private Method getAddPreferenceMethod(Object fragment) {
        Method[] addPrefMethods = com.sevtinge.hyperceiler.libhook.base.BaseHook.findMethodsByExactParameters(
            fragment.getClass(), void.class, String.class, String.class, String.class);

        if (addPrefMethods.length == 0) {
            return null;
        }

        addPrefMethods[0].setAccessible(true);
        return addPrefMethods[0];
    }

    private void hookAddPreferenceMethod(Method addPrefMethod) {
        if (!mHookedAddPrefMethods.add(addPrefMethod)) {
            return;
        }
        com.sevtinge.hyperceiler.libhook.base.BaseHook.hookMethod(addPrefMethod, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.setResult(null);

                Object thiz = param.getThisObject();
                ClassLoader cl = thiz.getClass().getClassLoader();

                try {
                    Context ctx = getContextFromPreferenceManager(thiz);
                    if (ctx == null) {
                        XposedLog.e(TAG, "Cannot find Context from PreferenceManager!");
                        return;
                    }

                    Object textPref = createTextPreference(ctx, cl, param.getArgs());
                    addPreferenceToCategory(thiz, cl, textPref);
                } catch (Throwable t) {
                    XposedLog.e(TAG, "Error in hookAddPreferenceMethod", t);
                }
            }
        });
    }

    private Context getContextFromPreferenceManager(Object thiz) {
        Object prefManager = com.sevtinge.hyperceiler.libhook.base.BaseHook.callMethod(thiz, "getPreferenceManager");
        if (prefManager == null) {
            return null;
        }
        Class<?> pmClass = prefManager.getClass();
        String methodName = mPrefManagerCtxMethodCache.get(pmClass);
        if (methodName == null) {
            Method[] ctxMethods = com.sevtinge.hyperceiler.libhook.base.BaseHook.findMethodsByExactParameters(
                pmClass, Context.class);
            if (ctxMethods.length == 0) {
                return null;
            }
            methodName = ctxMethods[0].getName();
            mPrefManagerCtxMethodCache.put(pmClass, methodName);
        }
        return (Context) com.sevtinge.hyperceiler.libhook.base.BaseHook.callMethod(prefManager, methodName);
    }

    private Object createTextPreference(Context ctx, ClassLoader cl, Object[] args) {
        Class<?> textPrefCls = mTextPrefCls;
        if (textPrefCls == null) {
            textPrefCls = com.sevtinge.hyperceiler.libhook.base.BaseHook.findClass("miuix.preference.TextPreference", cl);
            mTextPrefCls = textPrefCls;
        }
        Object textPref = com.sevtinge.hyperceiler.libhook.base.BaseHook.newInstance(textPrefCls, ctx);

        com.sevtinge.hyperceiler.libhook.base.BaseHook.callMethod(textPref, "setKey", args[0]);
        com.sevtinge.hyperceiler.libhook.base.BaseHook.callMethod(textPref, "setTitle", args[1]);
        com.sevtinge.hyperceiler.libhook.base.BaseHook.callMethod(textPref, "setText", args[2]);

        return textPref;
    }

    private void addPreferenceToCategory(Object thiz, ClassLoader cl, Object textPref) throws Exception {
        Class<?> thizClass = thiz.getClass();
        Field prefField = mPrefCategoryFieldCache.get(thizClass);
        if (prefField == null) {
            prefField = com.sevtinge.hyperceiler.libhook.base.BaseHook.findFirstFieldByExactType(
                thizClass,
                com.sevtinge.hyperceiler.libhook.base.BaseHook.findClass("androidx.preference.PreferenceCategory", cl)
            );
            if (prefField == null) {
                XposedLog.e(TAG, "Cannot find PreferenceCategory field!");
                return;
            }
            prefField.setAccessible(true);
            mPrefCategoryFieldCache.put(thizClass, prefField);
        }

        Object prefGroup = prefField.get(thiz);
        com.sevtinge.hyperceiler.libhook.base.BaseHook.callMethod(prefGroup, "addPreference", textPref);
    }

    private void addCustomPreferences(Method addPrefMethod, Object fragment, PackageInfo packageInfo, Resources modRes) throws Exception {
        Handler handler = new Handler(Looper.getMainLooper());

        addPrefMethod.invoke(fragment, "apk_versioncode",
            modRes.getString(R.string.app_details_apk_version_code),
            String.valueOf(packageInfo.getLongVersionCode()));

        addPrefMethod.invoke(fragment, "app_uid",
            modRes.getString(R.string.app_details_app_uid),
            String.valueOf(packageInfo.applicationInfo.uid));

        addPrefMethod.invoke(fragment, "data_path",
            modRes.getString(R.string.app_details_data_path),
            packageInfo.applicationInfo.dataDir);

        addPrefMethod.invoke(fragment, "apk_filename",
            modRes.getString(R.string.app_details_apk_file),
            packageInfo.applicationInfo.sourceDir);

        addPrefMethod.invoke(fragment, "min_sdk",
            modRes.getString(R.string.app_details_min_sdk),
            String.valueOf(packageInfo.applicationInfo.minSdkVersion));

        addPrefMethod.invoke(fragment, "target_sdk",
            modRes.getString(R.string.app_details_sdk),
            String.valueOf(packageInfo.applicationInfo.targetSdkVersion));

        handler.post(() -> {
            try {
                addPrefMethod.invoke(fragment, "open_in_market",
                    modRes.getString(R.string.app_details_playstore), "");
                addPrefMethod.invoke(fragment, "open_in_app",
                    modRes.getString(R.string.app_details_launch), "");
            } catch (Throwable t) {
                XposedLog.w(TAG, getPackageName(), "addCustomPreferences error", t);
            }
        });
    }

    private void hookPreferenceTreeClick(Object fragment) {
        Class<?> fragClass = fragment.getClass();
        if (!mHookedClickFragmentClasses.add(fragClass)) {
            return;
        }
        hookAllMethods(fragClass, "onPreferenceTreeClick", new IMethodHook() {
            @SuppressLint("DiscouragedApi")
            @Override
            public void before(HookParam param) {
                Object pref = param.getArgs()[0];
                if (pref == null) return;
                String key = (String) com.sevtinge.hyperceiler.libhook.base.BaseHook.callMethod(pref, "getKey");
                if (key == null) return;
                if (!"apk_filename".equals(key) && !"data_path".equals(key)
                    && !"open_in_market".equals(key) && !"open_in_app".equals(key)) {
                    return;
                }

                Activity act = resolveActivity(param.getThisObject());
                if (act == null) return;

                PackageInfo pkgInfo = null;
                try {
                    pkgInfo = readPackageInfo(param.getThisObject());
                } catch (Throwable ignored) {
                }
                if (pkgInfo == null) {
                    pkgInfo = mLastPackageInfo;
                }
                if (pkgInfo == null) return;

                String title = (String) com.sevtinge.hyperceiler.libhook.base.BaseHook.callMethod(pref, "getTitle");
                Resources modRes = getModuleRes(act);
                handlePreferenceClick(key, title, act, pkgInfo, modRes, param);
            }
        });
    }

    private Activity resolveActivity(Object fragment) {
        try {
            Object act = com.sevtinge.hyperceiler.libhook.base.BaseHook.callMethod(fragment, "getActivity");
            if (act instanceof Activity activity) {
                return activity;
            }
        } catch (Throwable ignored) {
        }
        return mLastActivityRef.get();
    }

    private void handlePreferenceClick(String key, String title, Activity act, PackageInfo pkgInfo, Resources modRes, HookParam param) {
        switch (key) {
            case "apk_filename" -> handleCopyPath(act, title, pkgInfo.applicationInfo.sourceDir, param);
            case "data_path" -> handleCopyPath(act, title, pkgInfo.applicationInfo.dataDir, param);
            case "open_in_market" -> handleOpenInMarket(act, pkgInfo, param);
            case "open_in_app" -> handleOpenInApp(act, pkgInfo, modRes, param);
        }
    }

    private void handleCopyPath(Activity act, String title, String path, HookParam param) {
        ClipboardManager clipboard = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText(title, path));

        Toast.makeText(act, act.getResources().getIdentifier(
                "app_manager_copy_pkg_to_clip", "string", act.getPackageName()),
            Toast.LENGTH_SHORT).show();

        param.setResult(true);
    }

    private void handleOpenInMarket(Activity act, PackageInfo pkgInfo, HookParam param) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW,
                Uri.parse("market://details?id=" + pkgInfo.packageName));
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            act.startActivity(intent);
        } catch (android.content.ActivityNotFoundException e) {
            Intent intent = new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://play.google.com/store/apps/details?id=" + pkgInfo.packageName));
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            act.startActivity(intent);
        }
        param.setResult(true);
    }

    private void handleOpenInApp(Activity act, PackageInfo pkgInfo, Resources modRes, HookParam param) {
        Intent launchIntent = act.getPackageManager().getLaunchIntentForPackage(pkgInfo.packageName);

        if (launchIntent == null) {
            Toast.makeText(act, modRes.getString(R.string.app_details_nolaunch),
                Toast.LENGTH_SHORT).show();
            return;
        }

        int user = getUserIdFromIntent(act);
        launchIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);

        if (user != 0) {
            startActivityAsUser(act, launchIntent, user);
        } else {
            act.startActivity(launchIntent);
        }

        param.setResult(true);
    }

    private int getUserIdFromIntent(Activity act) {
        try {
            int uid = act.getIntent().getIntExtra("am_app_uid", -1);
            return (int) com.sevtinge.hyperceiler.libhook.base.BaseHook.callStaticMethod(UserHandle.class, "getUserId", uid);
        } catch (Throwable t) {
            XposedLog.w(TAG, getPackageName(), "getUserIdFromIntent error", t);
            return 0;
        }
    }

    private void startActivityAsUser(Activity act, Intent intent, int user) {
        try {
            com.sevtinge.hyperceiler.libhook.base.BaseHook.callMethod(act, "startActivityAsUser", intent,
                com.sevtinge.hyperceiler.libhook.base.BaseHook.newInstance(UserHandle.class, user));
        } catch (Throwable t) {
            XposedLog.w(TAG, getPackageName(), "startActivityAsUser error", t);
        }
    }
}
