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
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Process;

import com.sevtinge.hyperceiler.common.log.ModuleLog;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import static com.sevtinge.hyperceiler.libhook.base.BaseHook.getObjectField;

final class HyperOsWidgetResponse {
    private static final String TAG = "LocalWidgetPicker";
    private static final int NO_ADAPTED_WIDGET = 32007;

    private final Method responseCode;
    private final Method isPay;
    private final Constructor<?> tip;
    private final Constructor<?> widget;
    private final Constructor<?> detail;
    private final Constructor<?> wrapper;

    static HyperOsWidgetResponse resolve(Class<?> wrapperType, Class<?> detailType) {
        try {
            return new HyperOsWidgetResponse(wrapperType, detailType);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            ModuleLog.w(TAG, "Unsupported picker detail model", e);
            return null;
        }
    }

    private HyperOsWidgetResponse(Class<?> wrapperType, Class<?> detailType) throws ReflectiveOperationException {
        responseCode = wrapperType.getMethod("getResponseCode");
        isPay = wrapperType.getMethod("isPay");

        // Derive the nested model types from the same overload that supplies the price flag.
        Constructor<?> match = null;
        for (Constructor<?> candidate : detailType.getConstructors()) {
            Class<?>[] types = candidate.getParameterTypes();
            if (types.length != 23 || types[2] != long.class || types[20] != boolean.class
                || types[21] != Long.class) continue;
            if (match != null) throw new NoSuchMethodException("Ambiguous widget detail constructor");
            match = candidate;
        }
        if (match == null) throw new NoSuchMethodException("Missing widget detail constructor");
        detail = match;
        Class<?>[] types = detail.getParameterTypes();
        tip = types[16].getConstructor(String.class, String.class);
        widget = types[18].getConstructor(String.class, String.class, String.class,
            String.class, String.class, int.class, int.class, int.class, List.class, int.class,
            boolean.class, Bundle.class);
        wrapper = wrapperType.getConstructor(List.class, String.class, String.class, String.class, int.class,
            String.class, String.class, String.class, String.class, String.class, types[16], ArrayList.class,
            boolean.class, int.class, Drawable.class, boolean.class);
    }

    void replaceIfMissing(Context context, Object[] args) {
        if (context == null || args[0] == null || args[1] == null) return;
        try {
            if (!Integer.valueOf(NO_ADAPTED_WIDGET).equals(responseCode.invoke(args[0]))) {
                return;
            }
            String pkg = requestPackage(args[1]);
            if (pkg == null || pkg.isEmpty()) return;
            Object result = localResponse(context, pkg);
            if (result != null) args[0] = result;
        } catch (ReflectiveOperationException | PackageManager.NameNotFoundException | RuntimeException | LinkageError e) {
            ModuleLog.w(TAG, "Keeping original picker response", e);
        }
    }

    // Resolve the package from this emission, never from a previous or concurrent page.
    // The captured Bundle's field name and the coroutine class number can change between builds.
    private static String requestPackage(Object frame) throws ReflectiveOperationException {
        Object currentFrame = frame;
        for (int depth = 0; depth < 4 && currentFrame != null; depth++) {
            String pkg = null;
            for (Field field : currentFrame.getClass().getDeclaredFields()) {
                if (field.getType() != Bundle.class || Modifier.isStatic(field.getModifiers())) continue;
                Bundle args = (Bundle) getObjectField(currentFrame, field.getName());
                String candidate = args == null ? null : args.getString("appPackage");
                if (candidate == null || candidate.isEmpty()) continue;
                if (pkg != null && !pkg.equals(candidate)) return null;
                pkg = candidate;
            }
            if (pkg != null) return pkg;
            currentFrame = currentFrame.getClass().getMethod("getCompletion").invoke(currentFrame);
        }
        return null;
    }

    private Object localResponse(Context context, String pkg)
        throws ReflectiveOperationException, PackageManager.NameNotFoundException {
        PackageManager pm = context.getPackageManager();
        PackageInfo app = pm.getPackageInfo(pkg, 0);
        String name = app.applicationInfo.loadLabel(pm).toString();
        String versionName = app.versionName == null ? "" : app.versionName;
        String resourcePrefix = "android.resource://" + pkg + "/";
        String icon = app.applicationInfo.icon != 0 ? resourcePrefix + app.applicationInfo.icon
            : "android.resource://android/" + android.R.drawable.sym_def_app_icon;
        int version = (int) app.getLongVersionCode();
        Object installInfo = tip.newInstance("", "");
        LocalWidgetContext widgetContext = new LocalWidgetContext();
        widgetContext.pm = pm;
        widgetContext.pkg = pkg;
        widgetContext.appName = name;
        widgetContext.versionName = versionName;
        widgetContext.version = version;
        widgetContext.resourcePrefix = resourcePrefix;
        widgetContext.appIcon = icon;
        widgetContext.installInfo = installInfo;
        List<Object> items = findLocalWidgets(context, widgetContext);
        return createResponse(items, widgetContext, app.applicationInfo.loadIcon(pm));
    }

    private List<Object> findLocalWidgets(Context context, LocalWidgetContext widgetContext)
        throws ReflectiveOperationException {
        List<Object> items = new ArrayList<>();
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        for (AppWidgetProviderInfo info : manager.getInstalledProvidersForPackage(
            widgetContext.pkg, Process.myUserHandle())) {
            Object item = createWidgetItem(widgetContext, info, items.size());
            if (item != null) items.add(item);
        }
        return items;
    }

    private Object createWidgetItem(LocalWidgetContext widgetContext, AppWidgetProviderInfo info, int index)
        throws ReflectiveOperationException {
        if (info.provider == null || !widgetContext.pkg.equals(info.provider.getPackageName())
            || !isSupported(widgetContext.pm, info)) return null;
        int x = info.targetCellWidth;
        int y = info.targetCellHeight;
        int style = sizeStyle(x, y);
        if (style == 0) return null;

        String provider = info.provider.getClassName();
        String label = info.loadLabel(widgetContext.pm);
        // PickerItemContainer must load an actual image before DragHelper accepts the widget.
        // Android resolves the provider's own resource qualifiers for light and dark modes.
        int image = info.previewImage != 0 ? info.previewImage : info.icon;
        String preview = image != 0 ? widgetContext.resourcePrefix + image : widgetContext.appIcon;
        // Widget implementation type 1, installed status 1.
        Object metadata = widget.newInstance(provider, label == null ? widgetContext.appName : label,
            "", preview, preview, index, x, y, null, 1, false, null);
        return detail.newInstance(provider, "0", 0L, 1, style, style, widgetContext.pkg,
            widgetContext.appIcon, widgetContext.appName, widgetContext.versionName,
            widgetContext.version, "", widgetContext.versionName, "", "", "",
            widgetContext.installInfo, null, metadata, null, false, null, null);
    }

    private static final class LocalWidgetContext {
        PackageManager pm;
        String pkg;
        String appName;
        String versionName;
        int version;
        String resourcePrefix;
        String appIcon;
        Object installInfo;
    }

    static boolean isSupported(PackageManager pm, AppWidgetProviderInfo info) {
        if (info.provider == null || sizeStyle(info.targetCellWidth, info.targetCellHeight) == 0) return false;
        if ((info.widgetCategory & AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) == 0
            || (info.widgetFeatures & AppWidgetProviderInfo.WIDGET_FEATURE_HIDE_FROM_PICKER) != 0) {
            return false;
        }
        try {
            Bundle receiver = pm.getReceiverInfo(info.provider, PackageManager.GET_META_DATA).metaData;
            return receiver != null && receiver.getBoolean("miuiWidget", false);
        } catch (PackageManager.NameNotFoundException ignored) {
            return false;
        }
    }

    private Object createResponse(List<Object> items, LocalWidgetContext widgetContext, Drawable appIcon)
        throws ReflectiveOperationException {
        if (items.isEmpty()) return null;
        // Local providers have no price; updateShow dereferences the price for paid details.
        Object result = wrapper.newInstance(items, widgetContext.pkg, widgetContext.appIcon,
            widgetContext.appName, widgetContext.version, widgetContext.versionName, "", "", "", "",
            widgetContext.installInfo, new ArrayList<String>(), false, 0, appIcon, false);
        return Boolean.FALSE.equals(isPay.invoke(result)) ? result : null;
    }

    // PickerDetailUtil.getItemInfoSizeStyle on Personal Assistant 25.41.91.
    static int sizeStyle(int x, int y) {
        if (x == 1) return y == 1 ? 9 : y == 2 ? 5 : 0;
        if (x == 2) return y == 1 ? 6 : y == 2 ? 1 : y == 3 ? 7 : 0;
        if (x == 4) return y == 1 ? 3 : y == 2 ? 2 : y == 4 ? 4 : 0;
        return 0;
    }
}
