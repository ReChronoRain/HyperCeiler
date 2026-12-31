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

public class CleanProcessTextMenu extends BaseHook {
    private static final String QUERY = "queryIntentActivitiesInternal";
    private static final String KEY = "system_framework_clean_process_text_apps";
    private static final int CLONE_USER = 999;

    @Override
    public void init() {
        Class<?> engine = findClassIfExists("com.android.server.pm.ComputerEngine");
        if (engine == null) return;
        // 澎湃 OS 4 的短参数重载会转发到这个入口，只处理一次返回结果。
        Method query = findMethodExactIfExists(engine, QUERY, Intent.class, String.class,
                long.class, long.class, int.class, int.class, int.class, boolean.class, boolean.class);
        TextFilter filter = new TextFilter();
        if (query != null && List.class.equals(query.getReturnType())) {
            hookMethod(query, filter);
        } else {
            hookAllMethods(engine, QUERY, filter);
        }
    }

    private static final class TextFilter implements IMethodHook {
        @Override
        public void after(HookParam param) {
            if (param.isSkipped() || param.getHasThrowable() || !(param.getResult() instanceof List<?> rows)
                    || rows.isEmpty()) return;
            Object[] args = param.getArgs();
            if (args.length == 0 || !(args[0] instanceof Intent intent)) return;
            try {
                if (!Intent.ACTION_PROCESS_TEXT.equals(intent.getAction())) return;
                Set<String> selected = PrefsBridge.getStringSet(KEY, null);
                if (selected == null || selected.isEmpty() || intent.getBooleanExtra("HyperCeiler", false)) return;
                filterRows(param, rows, selected);
            } catch (RuntimeException ignored) {
                // 应用传入的数据可能无效，此时保留原结果。
            }
        }
    }

    private static void filterRows(HookParam param, List<?> rows, Set<String> selected) {
        // 只有裸包名时无需反复拼接用户后缀。
        boolean checkSuffix = selected.size() >= rows.size() || hasUserSuffix(selected);
        ArrayList<Object> filtered = null;
        Map<String, Boolean> decisions = null;
        PackageManager pm = null;
        int index = 0;
        for (Object item : rows) {
            String pkg = packageName(item);
            Boolean hide = previousDecision(decisions, pkg);
            if (pkg != null && hide == null && originalSelected(selected, pkg, checkSuffix)) {
                hide = checkSuffix && selected.contains(pkg + "|999");
                if (!hide) {
                    if (pm == null) {
                        Object context = getObjectField(param.getThisObject(), "mContext");
                        if (!(context instanceof Context ctx)) return;
                        pm = ctx.getPackageManager();
                    }
                    hide = !hasClone(pm, pkg);
                }
                if (decisions == null) decisions = new HashMap<>();
                decisions.put(pkg, hide);
            }
            if (Boolean.TRUE.equals(hide)) {
                if (filtered == null) filtered = copyPrefix(rows, index);
            } else if (filtered != null) {
                filtered.add(item);
            }
            index++;
        }
        if (filtered != null) param.setResult(filtered);
    }

    private static Boolean previousDecision(Map<String, Boolean> decisions, String pkg) {
        return pkg == null || decisions == null ? null : decisions.get(pkg);
    }

    private static String packageName(Object item) {
        if (!(item instanceof ResolveInfo info) || info.activityInfo == null) return null;
        return info.activityInfo.packageName;
    }

    // 首次命中才复制前缀。原列表可能只读，系统仍可能复用它。
    private static ArrayList<Object> copyPrefix(List<?> rows, int end) {
        ArrayList<Object> copy = new ArrayList<>(rows.size() - 1);
        if (end > 0) copy.addAll(rows.subList(0, end));
        return copy;
    }

    private static boolean hasUserSuffix(Set<String> selected) {
        for (String entry : selected) {
            if (entry != null && (entry.endsWith("|0") || entry.endsWith("|999"))) return true;
        }
        return false;
    }

    private static boolean originalSelected(Set<String> selected, String pkg, boolean checkSuffix) {
        return selected.contains(pkg) || (checkSuffix && selected.contains(pkg + "|0"));
    }

    private static boolean hasClone(PackageManager pm, String pkg) {
        try {
            return callMethod(pm, "getPackageInfoAsUser", pkg, 0, CLONE_USER) != null;
        } catch (Throwable unavailable) {
            // 当前设备可能未创建分身用户，或该应用没有分身。
            return false;
        }
    }
}
