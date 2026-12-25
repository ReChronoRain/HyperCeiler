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

package com.sevtinge.hyperceiler.libhook.rules.personalassistant;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Process;

import com.sevtinge.hyperceiler.common.log.ModuleLog;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import static com.sevtinge.hyperceiler.libhook.base.BaseHook.callMethod;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.hookMethod;

final class LocalWidgetAppList {
    private static final String TAG = "LocalWidgetPicker";
    private static final String CLASSIC_ENTRY = "classic_widget_entry";

    private final Constructor<?> item;
    private final Method appPackage;
    private final Method context;
    private final Method view;
    private final Method viewModel;
    private final Method data;
    private final Method submit;
    private final Method showContent;
    private final Method loaded;
    private final Method empty;

    static LocalWidgetAppList resolve(Class<?> fragment, Class<?> itemType) {
        try {
            return new LocalWidgetAppList(fragment, itemType);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            ModuleLog.w(TAG, "Unsupported picker app list", e);
            return null;
        }
    }

    private LocalWidgetAppList(Class<?> fragment, Class<?> itemType) throws ReflectiveOperationException {
        item = itemType.getConstructor(String.class, String.class, String.class, int.class,
            String.class, String.class, int.class, String.class, Drawable.class, int.class);
        appPackage = itemType.getMethod("getAppPackage");
        context = fragment.getMethod("getContext");
        view = fragment.getMethod("getView");
        viewModel = findMethod(fragment, "getMPickerListViewModel");
        data = findMethod(viewModel.getReturnType(), "getMData");
        submit = findMethod(fragment, "setAdapterData", List.class);
        showContent = findMethod(fragment, "showContent");
        loaded = fragment.getDeclaredMethod("onAllDataLoaded");
        empty = fragment.getDeclaredMethod("showEmpty");
    }

    private static Method findMethod(Class<?> type, String name, Class<?>... parameters)
        throws NoSuchMethodException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                return current.getDeclaredMethod(name, parameters);
            } catch (NoSuchMethodException ignored) {
                // Kotlin property accessors may be declared in the base fragment.
            }
        }
        throw new NoSuchMethodException(name);
    }

    void install() {
        hookMethod(loaded, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                appendMissing(param.getThisObject(), false);
            }
        });
        hookMethod(empty, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                appendMissing(param.getThisObject(), true);
            }
        });
    }

    private void appendMissing(Object fragment, boolean emptyPage) {
        try {
            Context appContext = (Context) context.invoke(fragment);
            if (appContext == null || view.invoke(fragment) == null) return;
            Object model = callMethod(fragment, viewModel.getName());
            Object current = callMethod(model, data.getName());
            if (!(current instanceof ArrayList<?>)) return;
            @SuppressWarnings("unchecked")
            List<Object> rows = (List<Object>) current;
            Set<String> existing = new HashSet<>();
            int insertion = rows.size();
            for (int i = 0; i < rows.size(); i++) {
                String pkg = (String) appPackage.invoke(rows.get(i));
                existing.add(pkg);
                if (CLASSIC_ENTRY.equals(pkg)) insertion = i;
            }
            List<Object> additions = localApps(appContext, existing);
            if (!additions.isEmpty()) {
                // Run after the host's classic-entry notifications, preserving its shared model list.
                rows.addAll(insertion, additions);
                callMethod(fragment, submit.getName(), rows);
            }
            if (emptyPage && !rows.isEmpty()) callMethod(fragment, showContent.getName());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            ModuleLog.w(TAG, "Unable to supplement picker app list", e);
        }
    }

    private List<Object> localApps(Context context, Set<String> existing) throws ReflectiveOperationException {
        PackageManager pm = context.getPackageManager();
        Map<String, Integer> counts = new TreeMap<>();
        Set<ComponentName> providers = new HashSet<>();
        for (AppWidgetProviderInfo info : AppWidgetManager.getInstance(context)
            .getInstalledProvidersForProfile(Process.myUserHandle())) {
            if (info.provider == null || existing.contains(info.provider.getPackageName())
                || !providers.add(info.provider) || !HyperOsWidgetResponse.isSupported(pm, info)) continue;
            counts.merge(info.provider.getPackageName(), 1, Integer::sum);
        }
        List<Object> additions = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            try {
                String pkg = entry.getKey();
                PackageInfo app = pm.getPackageInfo(pkg, 0);
                if (app.applicationInfo == null) continue;
                String name = app.applicationInfo.loadLabel(pm).toString();
                String icon = app.applicationInfo.icon == 0
                    ? "android.resource://android/" + android.R.drawable.sym_def_app_icon
                    : "android.resource://" + pkg + "/" + app.applicationInfo.icon;
                additions.add(item.newInstance("1", pkg, name, (int) app.getLongVersionCode(),
                    app.versionName, icon, entry.getValue(), "", app.applicationInfo.loadIcon(pm), 1000));
            } catch (PackageManager.NameNotFoundException ignored) {
                // An app may be removed while the provider list is being read.
            }
        }
        return additions;
    }
}

