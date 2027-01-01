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

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion;

import android.content.Context;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class DisableTransparent extends BaseHook {
    @Override
    public void init() {
        // from https://www.coolapk.com/feed/52893204?shareKey=YTA3MTRkZGJmYTJmNjVlNmI4MTY~&shareUid=1499664&shareFrom=com.coolapk.app_5.3
        IMethodHook returnFalse = new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.setResult(false);
            }
        };
        if (isMoreAndroidVersion(36)) {
            findAndHookMethod(
                    "com.android.systemui.statusbar.notification.row.NotificationRowContentBinderInjectorImpl",
                    "isTransparent",
                    Context.class,
                    returnFalse
            );
            Class<?> headerWrapperInjector = findClassIfExists(
                    "com.android.systemui.statusbar.notification.row.wrapper.NotificationHeaderViewWrapperInjector"
            );
            if (headerWrapperInjector != null) {
                hookAllMethods(headerWrapperInjector, "shouldTransParent", returnFalse);
            }
            Class<?> effectUtils = findClassIfExists(
                    "com.android.systemui.statusbar.notification.style.domain.NotificationEffectUtils"
            );
            if (effectUtils != null) {
                hookAllMethods(effectUtils, "isTransparentMode", returnFalse);
            }
        } else {
            findAndHookMethod(
                    "com.android.systemui.statusbar.notification.row.NotificationContentInflaterInjector",
                    "isTransparent",
                    returnFalse
            );
        }

    }
}
