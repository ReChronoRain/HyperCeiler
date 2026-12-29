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
package com.sevtinge.hyperceiler.libhook.rules.systemframework.others;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.view.View;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** Filters chooser results without modifying the caller's intent or the package manager's list. */
final class ChooserFilter implements IMethodHook {
    private static final String ENGINE = "com.android.server.pm.ComputerEngine";
    private static final String QUERY = "queryIntentActivitiesInternal";
    private static final String RESOLVER = "miui.securityspace.XSpaceResolverActivityHelper$ResolverActivityRunner";
    private static final int CLONE_USER = 999;

    enum Menu {
        OPEN("system_framework_clean_open_apps"),
        SHARE("system_framework_clean_share_apps"),
        TEXT("system_framework_clean_process_text_apps");

        final String key;

        Menu(String key) {
            this.key = key;
        }
    }

    private final Menu menu;

    ChooserFilter(Menu menu) {
        this.menu = menu;
    }

    void install() {
        Class<?> engine = BaseHook.findClassIfExists(ENGINE);
        if (engine != null) {
            // OS4's four- and five-argument entry points delegate to this method.
            Method query = BaseHook.findMethodExactIfExists(engine, QUERY, Intent.class, String.class,
                    long.class, long.class, int.class, int.class, int.class, boolean.class, boolean.class);
            if (query != null && query.getReturnType() == List.class) {
                BaseHook.hookMethod(query, this);
            } else {
                BaseHook.hookAllMethods(engine, QUERY, this);
            }
        }
        if (menu == Menu.TEXT) return;
        Class<?> resolver = BaseHook.findClassIfExists(RESOLVER);
        if (resolver == null) return;
        BaseHook.hookAllMethods(resolver, "run", new IMethodHook() {
            @Override
            public void after(HookParam param) {
                if (param.isSkipped() || param.getHasThrowable()) return;
                try {
                    selectRemainingApp(param.getThisObject());
                } catch (RuntimeException ignored) {
                    // Unknown vendor layout or unreadable extras. Keep the system chooser.
                }
            }
        });
    }

    private boolean accepts(Intent intent) {
        String action = intent.getAction();
        return switch (menu) {
            case OPEN -> Intent.ACTION_VIEW.equals(action);
            case TEXT -> Intent.ACTION_PROCESS_TEXT.equals(action);
            case SHARE -> {
                if (!Intent.ACTION_SEND.equals(action) && !Intent.ACTION_SENDTO.equals(action)
                        && !Intent.ACTION_SEND_MULTIPLE.equals(action)) yield false;
                String data = intent.getDataString();
                yield data == null || !data.contains(":");
            }
        };
    }

    @Override
    public void after(HookParam param) {
        if (param.isSkipped() || param.getHasThrowable() || !(param.getResult() instanceof List<?> rows)
                || rows.isEmpty()) return;
        Object[] args = param.getArgs();
        if (args.length == 0 || !(args[0] instanceof Intent intent)) return;
        try {
            if (!accepts(intent)) return;
            String type = null;
            if (menu == Menu.OPEN) {
                if (args.length < 2) return;
                type = CleanOpenMenu.contentType(intent, args[1]);
                if (type == null) return;
            }
            // The remote preference handle is live. Read each selection once per
            // request instead of installing systemReady observers and caching it again.
            Set<String> selected = PrefsBridge.getStringSet(menu.key, null);
            if (selected == null || selected.isEmpty() || intent.getBooleanExtra("HyperCeiler", false)) return;

            ArrayList<Object> filtered = null;
            Map<String, Boolean> decisions = null;
            PackageManager pm = null;
            int index = 0;
            for (Object item : rows) {
                index++;
                if (filtered != null) filtered.add(item);
                if (!(item instanceof ResolveInfo info) || info.activityInfo == null) continue;
                String pkg = info.activityInfo.packageName;
                if (pkg == null || !originalSelected(selected, pkg)) continue;

                Boolean hide = decisions == null ? null : decisions.get(pkg);
                if (hide == null) {
                    hide = matchesType(pkg, "|0", type);
                    if (hide && !(selected.contains(pkg + "|999") && matchesType(pkg, "|999", type))) {
                        if (pm == null) {
                            Object context = BaseHook.getObjectField(param.getThisObject(), "mContext");
                            if (!(context instanceof Context ctx)) return;
                            pm = ctx.getPackageManager();
                        }
                        hide = !hasClone(pm, pkg);
                    }
                    if (decisions == null) decisions = new HashMap<>();
                    decisions.put(pkg, hide);
                }
                if (hide) {
                    if (filtered == null) {
                        filtered = new ArrayList<>(rows.size());
                        filtered.addAll(rows.subList(0, index - 1));
                    } else {
                        filtered.remove(filtered.size() - 1);
                    }
                }
            }
            if (filtered != null) param.setResult(filtered);
        } catch (RuntimeException ignored) {
            // Nothing was modified in place. A malformed parcel must not change resolution.
        }
    }

    private static boolean originalSelected(Set<String> selected, String pkg) {
        return selected.contains(pkg) || selected.contains(pkg + "|0");
    }

    private boolean matchesType(String pkg, String user, String type) {
        return menu != Menu.OPEN || CleanOpenMenu.matches(pkg + user, type);
    }

    private static boolean hasClone(PackageManager pm, String pkg) {
        try {
            return BaseHook.callMethod(pm, "getPackageInfoAsUser", pkg, 0, CLONE_USER) != null;
        } catch (Throwable unavailable) {
            // The user or package may not exist on this build.
            return false;
        }
    }

    private void selectRemainingApp(Object runner) {
        Object source = BaseHook.getObjectField(runner, "mOriginalIntent");
        if (!(source instanceof Intent intent) || !accepts(intent) || intent.getBooleanExtra("HyperCeiler", false)) return;
        Object target = BaseHook.getObjectField(runner, "mAimPackageName");
        if (!(target instanceof String pkg)) return;
        Set<String> selected = PrefsBridge.getStringSet(menu.key, null);
        if (selected == null || selected.isEmpty()) return;
        boolean original = originalSelected(selected, pkg);
        boolean clone = selected.contains(pkg + "|999");
        if (!original && !clone) return;
        if (!(BaseHook.getObjectField(runner, "mContext") instanceof Context context)) return;
        if (menu == Menu.OPEN) {
            String type = CleanOpenMenu.contentType(intent, null);
            if (type == null && "content".equals(intent.getScheme()) && intent.getData() != null) {
                type = context.getContentResolver().getType(intent.getData());
            }
            if (type == null) return;
            original = original && matchesType(pkg, "|0", type);
            clone = clone && matchesType(pkg, "|999", type);
        }
        if (original == clone) return;
        if (!(BaseHook.getObjectField(runner, "mRootView") instanceof View root)) return;
        int id = context.getResources().getIdentifier(original ? "app2" : "app1", "id", "android.miui");
        if (id == 0) return;
        View remaining = root.findViewById(id);
        if (remaining != null) remaining.performClick();
    }
}
