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
package com.sevtinge.hyperceiler.libhook.rules.systemui.navigation;

import android.content.Context;
import android.view.Display;
import android.view.WindowManager;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;

public class NavigationCustom extends BaseHook {
    @Override
    public void init() {

        float mNavigationHeight = ((float) PrefsBridge.getInt("system_ui_navigation_custom_height", 100) / 10);
        float mNavigationHeightLand = ((float) PrefsBridge.getInt("system_ui_navigation_custom_height_land", 100) / 10);
        float mNavigationFrameHeight = ((float) PrefsBridge.getInt("system_ui_navigation_frame_custom_height", 100) / 10);
        float mNavigationFrameHeightLand = ((float) PrefsBridge.getInt("system_ui_navigation_frame_custom_height_land", 100) / 10);

        try {
            setDensityReplacement("*", "dimen", "navigation_bar_height", mNavigationHeight);
        } catch (Exception e) {
            XposedLog.e(TAG, getPackageName(), "navigation_bar_height error", e);
        }
        try {
            setDensityReplacement("*", "dimen", "navigation_bar_height_landscape", mNavigationHeightLand);
        } catch (Exception e) {
            XposedLog.e(TAG, getPackageName(), "navigation_bar_height_landscape error", e);
        }
        try {
            setDensityReplacement("*", "dimen", "navigation_bar_frame_height", mNavigationFrameHeight);
        } catch (Exception e) {
            XposedLog.e(TAG, getPackageName(), "navigation_bar_frame_height error", e);
        }
        try {
            setDensityReplacement("*", "dimen", "navigation_bar_frame_height_landscape", mNavigationFrameHeightLand);
        } catch (Exception e) {
            XposedLog.e(TAG, getPackageName(), "navigation_bar_frame_height_landscape error", e);
        }

        if (com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion(4f)) {
            hookLandscape(mNavigationHeightLand, mNavigationFrameHeightLand);
        }
    }

    private static Display displayFor(Context context) {
        try {
            return context.getDisplay();
        } catch (UnsupportedOperationException ignored) {
            // Some builds keep a non-visual context on NavigationBar.
            WindowManager manager = context.getSystemService(WindowManager.class);
            return manager == null ? null : manager.getDefaultDisplay();
        }
    }

    private void hookLandscape(float insetDp, float frameDp) {
        for (String name : new String[]{"com.android.systemui.navigationbar.views.NavigationBar",
                                       "com.android.systemui.navigationbar.NavigationBar"}) {
            Class<?> type = findClassIfExists(name);
            if (type == null) continue;
            try {
                Method build = type.getDeclaredMethod("getBarLayoutParamsForRotation", int.class);
                Field context = type.getDeclaredField("mContext");
                if (build.getReturnType() != WindowManager.LayoutParams.class
                    || !Context.class.isAssignableFrom(context.getType())) continue;
                context.setAccessible(true);
                hookMethod(build, new IMethodHook() {
                    @Override public void after(HookParam param) {
                        try {
                            if (param.getResult() instanceof WindowManager.LayoutParams layout
                                && param.getArgs()[0] instanceof Integer rotation
                                && context.get(param.getThisObject()) instanceof Context ctx) {
                                NavigationBarLayout.apply(layout, displayFor(ctx), rotation,
                                    ctx.getResources().getDisplayMetrics().density, insetDp, frameDp);
                            }
                        } catch (ReflectiveOperationException | RuntimeException ignored) {
                            // Other SystemUI builds can omit the public bottom-inset provider.
                        }
                    }
                });
                return;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Keep the dimension replacements for older or different implementations.
            }
        }
    }
}
