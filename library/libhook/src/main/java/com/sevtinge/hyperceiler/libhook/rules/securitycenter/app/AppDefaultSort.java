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

import android.os.Bundle;

import androidx.fragment.app.Fragment;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Field;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class AppDefaultSort extends BaseHook {
    private static final String MANAGE_FRAGMENT = "com.miui.appmanager.fragment.ManageFragment";

    @Override
    public void init() {
        Class<?> activity = findClassIfExists("com.miui.appmanager.AppManagerMainActivity");
        if (activity == null) return;

        IMethodHook applyOrder = new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.getArgs()[0] = checkBundle((Bundle) param.getArgs()[0]);
            }
        };
        findAndHookMethod(activity, "onCreate", Bundle.class, applyOrder);
        Class<?> fragment = resolveFragment(activity);
        if (fragment != null) {
            findAndHookMethod(fragment, "onActivityCreated", Bundle.class, applyOrder);
        }
    }

    private static Class<?> resolveFragment(Class<?> activity) {
        // Some builds declare both AppFragment and ManageFragment. Only the
        // latter consumes the sort state, and reflection does not specify field order.
        Class<?> hostFragment = findClassIfExists("androidx.fragment.app.Fragment");
        Class<?> fallback = null;
        for (Field field : activity.getDeclaredFields()) {
            Class<?> type = field.getType();
            if (!Fragment.class.isAssignableFrom(type)
                    && (hostFragment == null || !hostFragment.isAssignableFrom(type))) continue;
            if (type == Fragment.class || type == hostFragment) continue;
            try {
                type.getDeclaredMethod("onActivityCreated", Bundle.class);
            } catch (NoSuchMethodException | LinkageError ignored) {
                continue;
            }
            if (MANAGE_FRAGMENT.equals(type.getName())) return type;
            if (fallback == null) fallback = type;
        }
        return fallback;
    }

    public static Bundle checkBundle(Bundle bundle) {
        int order = PrefsBridge.getStringAsInt("security_center_app_default_sort", 0);
        if (order < 1 || order > 4) return bundle;
        if (bundle == null) bundle = new Bundle();
        // Both spellings are used by Security Center versions in the wild.
        bundle.putInt("current_sory_type", order - 1);
        bundle.putInt("current_sort_type", order - 1);
        return bundle;
    }
}
