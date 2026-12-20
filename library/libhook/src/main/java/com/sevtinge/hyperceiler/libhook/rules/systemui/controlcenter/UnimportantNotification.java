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
package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import java.lang.reflect.Method;
import java.util.ArrayList;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class UnimportantNotification extends BaseHook {
    private static final String FOLD_COORDINATOR_CLASS =
            "com.android.systemui.statusbar.notification.collection.coordinator.FoldCoordinator";
    private static final String NOTIFICATION_ENTRY_CLASS =
            "com.android.systemui.statusbar.notification.collection.NotificationEntry";
    private static final String SHOULD_IGNORE_ENTRY = "shouldIgnoreEntry";

    @Override
    public void init() {
        findAndHookMethod(
                FOLD_COORDINATOR_CLASS + "$shadeExpansionListener$1",
                "onPanelExpansionChanged$1",
                "com.android.systemui.shade.ShadeExpansionChangeEvent",
                new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        Object foldCoordinator = getObjectField(param.getThisObject(), "this$0");
                        setObjectField(foldCoordinator, "mPendingNotifications", new ArrayList<>());
                    }
                }
        );

        IMethodHook ignoreHook = createIgnoreEntryHook();
        Method coordinatorMethod = findCoordinatorShouldIgnoreMethod();
        if (coordinatorMethod != null) {
            hookMethod(coordinatorMethod, ignoreHook);
            return;
        }

        Class<?> utilClass = findNotificationUtilClass();
        if (utilClass != null) {
            hookAllMethods(utilClass, SHOULD_IGNORE_ENTRY, ignoreHook);
        }
    }

    private Method findCoordinatorShouldIgnoreMethod() {
        Class<?> coordinatorClass = findClassIfExists(FOLD_COORDINATOR_CLASS);
        Class<?> entryClass = findClassIfExists(NOTIFICATION_ENTRY_CLASS);
        if (coordinatorClass == null || entryClass == null) {
            return null;
        }
        return findMethodExactIfExists(
                coordinatorClass,
                "access$" + SHOULD_IGNORE_ENTRY,
                coordinatorClass,
                entryClass
        );
    }

    private Class<?> findNotificationUtilClass() {
        Class<?> utilClass = findClassIfExists("com.android.systemui.statusbar.notification.utils.NotificationUtil");
        if (utilClass != null) {
            return utilClass;
        }
        return findClassIfExists("com.android.systemui.statusbar.notification.NotificationUtil");
    }

    private IMethodHook createIgnoreEntryHook() {
        return new IMethodHook() {
            @Override
            public void after(HookParam param) {
                param.setResult(true);
            }
        };
    }
}
