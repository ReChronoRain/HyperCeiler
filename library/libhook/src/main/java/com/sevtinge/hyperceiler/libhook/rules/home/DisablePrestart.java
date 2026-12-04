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

package com.sevtinge.hyperceiler.libhook.rules.home;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class DisablePrestart extends BaseHook {
    @Override
    public void init() {
        // OS3 桌面仅由 PreLaunchAppUtil 触发点击预启动，直接定向拦截避免全局 hook SystemProperties.getBoolean
        Class<?> preLaunchAppUtil = findClassIfExists("com.miui.home.isolate.Utils.PreLaunchAppUtil");
        if (preLaunchAppUtil != null) {
            hookAllMethods(preLaunchAppUtil, "preLaunchProcess", returnConstant(false));
            try {
                Field enableField = preLaunchAppUtil.getDeclaredField("isEnableTouchDown");
                enableField.setAccessible(true);
                boolean original = enableField.getBoolean(null);
                if (original) {
                    enableField.setBoolean(null, false);
                    registerHotReloadCleanup(() -> {
                        try {
                            enableField.setBoolean(null, true);
                        } catch (Throwable ignored) {
                        }
                    });
                }
            } catch (Throwable ignored) {
            }
            return;
        }

        findAndHookMethod("com.miui.launcher.utils.SystemProperties", "getBoolean", String.class, boolean.class, new IMethodHook() {
            private final Set<String> prop = new HashSet<>(Arrays.asList(
                "persist.sys.usap_pool_enabled",
                "persist.sys.dynamic_usap_enabled",
                "persist.sys.prestart.proc",
                "persist.sys.prestart.feedback.enable",
                "persist.sys.launch_response_optimization.enable"
            ));

            @Override
            public void before(HookParam param) {
                String key = (String) param.getArgs()[0];
                if (prop.contains(key)) {
                    param.setResult(false);
                }
            }
        });
    }
}