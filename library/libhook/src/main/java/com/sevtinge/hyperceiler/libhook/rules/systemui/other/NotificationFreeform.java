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
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion;

import android.app.PendingIntent;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import io.github.libxposed.api.XposedInterface;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class NotificationFreeform extends BaseHook {
    @Override
    public void init() {
        if (isMoreHyperOSVersion(4f)) {
            Class<?> host = findClassIfExists(
                "com.android.systemui.statusbar.notification.policy.AppMiniWindowManagerImpl");
            NotificationSlideScope scope = NotificationSlideScope.bind(host);
            if (scope == null) return;

            // 入口提示和手势都依赖原生计算结果。等布局方法返回再写标志会漏掉本次提示条。
            // 保留系统对锁屏、分屏、前台应用、特殊页面和目标类型的检查。
            findAndChainMethod(host, "canNotificationSlide", String.class, PendingIntent.class,
                (XposedInterface.Hooker) chain -> {
                    Object token = scope.enter(chain.getThisObject(), chain.getArg(0), chain.getArg(1));
                    try {
                        return chain.proceed();
                    } finally {
                        scope.exit(token);
                    }
                });
            return;
        }

        // 旧版使用独立的通知行字段，按原版本分支兼容。
        boolean modern = isMoreAndroidVersion(36);
        String owner = modern ? "ExpandableNotificationRowInjector" : "MiuiExpandableNotificationRow";
        String field = modern ? "canSlide" : "mCanSlide";
        findAndHookMethod("com.android.systemui.statusbar.notification.row." + owner,
            "updateMiniWindowBar", new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    setObjectField(param.getThisObject(), field, true);
                }
            });
    }
}
