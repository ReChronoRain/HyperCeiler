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
package com.sevtinge.hyperceiler.libhook.rules.systemui.other;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion;

import android.app.PendingIntent;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

import java.lang.reflect.Method;
import java.util.AbstractList;
import java.util.Collections;
import java.util.List;

public class NotificationFreeform extends BaseHook {
    private static final class AllowAllSlideList extends AbstractList<Object> {
        private final List<?> delegate;

        AllowAllSlideList(List<?> delegate) {
            this.delegate = delegate != null ? delegate : Collections.emptyList();
        }

        @Override
        public Object get(int index) {
            return delegate.get(index);
        }

        @Override
        public int size() {
            return delegate.size();
        }

        @Override
        public boolean contains(Object o) {
            return o != null;
        }
    }

    @Override
    public void init() {
        if (isMoreAndroidVersion(36)) {
            if (hookMiniWindowSlideAllowList()) {
                return;
            }
            Class<?> rowInjectorClass = findClassIfExists(
                    "com.android.systemui.statusbar.notification.row.ExpandableNotificationRowInjector"
            );
            if (rowInjectorClass != null) {
                IMethodHook enableSlideHook = new IMethodHook() {
                    @Override
                    public void after(HookParam param) {
                        setObjectField(param.getThisObject(), "canSlide", true);
                    }
                };
                Method updateMiniWindowBar = findMethodExactIfExists(rowInjectorClass, "updateMiniWindowBar");
                if (updateMiniWindowBar != null) {
                    hookMethod(updateMiniWindowBar, enableSlideHook);
                }
                Method updateFreeformTipView = findMethodExactIfExists(rowInjectorClass, "updateFreeformTipView");
                if (updateFreeformTipView != null) {
                    hookMethod(updateFreeformTipView, enableSlideHook);
                }
            }
        } else {
            findAndHookMethod("com.android.systemui.statusbar.notification.row.MiuiExpandableNotificationRow", "updateMiniWindowBar", new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    setObjectField(param.getThisObject(), "mCanSlide", true);
                }
            });
        }
    }

    private boolean hookMiniWindowSlideAllowList() {
        Method canSlideMethod = findCanSlideMethod();
        if (canSlideMethod == null) {
            return false;
        }
        hookMethod(canSlideMethod, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object settingsManager = getObjectField(param.getThisObject(), "notificationSettingsManager");
                if (settingsManager != null) {
                    wrapSlideAllowListField(settingsManager, "mAllowNotificationSlide");
                    wrapSlideAllowListField(settingsManager, "mAllowNotificationSlideLocal");
                }
            }
        });
        return true;
    }

    private Method findCanSlideMethod() {
        Class<?> managerClass = findClassIfExists(
                "com.android.systemui.statusbar.notification.policy.AppMiniWindowManagerImpl"
        );
        Class<?> settingsManagerClass = findClassIfExists(
                "com.miui.systemui.notification.NotificationSettingsManager"
        );
        if (managerClass == null || settingsManagerClass == null) {
            return null;
        }
        boolean hasFields = findFieldIfExists(managerClass, "notificationSettingsManager") != null
                && findFieldIfExists(settingsManagerClass, "mAllowNotificationSlide") != null
                && findFieldIfExists(settingsManagerClass, "mAllowNotificationSlideLocal") != null;
        if (!hasFields) {
            return null;
        }
        return findMethodExactIfExists(
                managerClass,
                "canNotificationSlide",
                String.class,
                PendingIntent.class
        );
    }

    private void wrapSlideAllowListField(Object settingsManager, String fieldName) {
        Object existing = getObjectField(settingsManager, fieldName);
        if (!(existing instanceof AllowAllSlideList)) {
            List<?> source = existing instanceof List<?> list ? list : null;
            setObjectField(settingsManager, fieldName, new AllowAllSlideList(source));
        }
    }
}
