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

package com.sevtinge.hyperceiler.libhook.rules.systemframework.others;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Field;

/**
 * 系统框架侧拦截应用预启动（touch-down preStartProcess）与系统后台预加载（PreloadAppControllerImpl）。
 * 无论桌面是 Java 版还是 HyperOS 4 Rust/Flutter 版（含 8.x 新版本），所有预启动和后台预加载最终都汇聚到 system_server。
 */
public class DisablePrestartFramework extends BaseHook {

    @Override
    public void init() {
        Class<?> preStartFeedback = findClassIfExists("com.android.server.am.PreStartFeedbackImpl");
        if (preStartFeedback != null) {
            hookAllMethods(preStartFeedback, "isAllowedPreStartProcess", returnConstant(false));
        }

        Class<?> processManagerService = findClassIfExists("com.android.server.am.ProcessManagerService");
        if (processManagerService != null) {
            hookAllMethods(processManagerService, "preStartProcess", returnConstant(null));
        }

        Class<?> processStarter = findClassIfExists("com.android.server.am.ProcessStarter");
        if (processStarter != null) {
            hookAllMethods(processStarter, "preStartProcess", returnConstant(null));
        }

        Class<?> processListStub = findClassIfExists("com.android.server.am.ProcessListStubImpl");
        if (processListStub != null) {
            hookAllMethods(processListStub, "preStartProcess", returnConstant(null));
        }

        Class<?> preloadAppController = findClassIfExists("com.android.server.am.PreloadAppControllerImpl");
        if (preloadAppController != null) {
            hookAllMethods(preloadAppController, "preloadAppEnqueue", returnConstant(null));
            hookAllMethods(preloadAppController, "isEnable", returnConstant(false));
            try {
                Field enableField = preloadAppController.getDeclaredField("ENABLE");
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
        }
    }
}
