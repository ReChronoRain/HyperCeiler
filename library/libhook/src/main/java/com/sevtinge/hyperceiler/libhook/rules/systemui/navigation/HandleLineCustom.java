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

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion;

import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.RectF;
import android.view.View;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class HandleLineCustom extends BaseHook {
    @Override
    public void init() {
        float mNavigationHandleRadius = (float) PrefsBridge.getInt("system_ui_navigation_handle_custom_thickness", 185) / 100;
        try {
            setDensityReplacement("com.android.systemui", "dimen", "navigation_handle_radius", mNavigationHandleRadius);
        } catch (Exception e) {
            XposedLog.w(TAG, getPackageName(), e.toString());
        }
        int mNavigationHandleLightColor =
                PrefsBridge.getInt("system_ui_navigation_handle_custom_color", -872415232);
        int mNavigationHandleDarkColor =
                PrefsBridge.getInt("system_ui_navigation_handle_custom_color_dark", -1);
        setObjectReplacement("com.android.systemui", "color",
                "navigation_bar_home_handle_dark_color", mNavigationHandleLightColor);
        setObjectReplacement("com.android.systemui", "color",
                "navigation_bar_home_handle_light_color", mNavigationHandleDarkColor);

        if (isHyperOSVersion(4f)) installBoundsCorrection();
    }

    private void installBoundsCorrection() {
        Class<?> type = findClassIfExists("com.android.systemui.navigationbar.gestural.NavigationHandle");
        if (type == null || !View.class.isAssignableFrom(type)) return;
        try {
            Method compute = type.getDeclaredMethod("computePillGeometry", boolean.class);
            Field bounds = findFieldIfExists(type, "mLastPillRect");
            if (bounds == null || bounds.getDeclaringClass() != type) return;
            if (compute.getReturnType() != void.class || Modifier.isStatic(compute.getModifiers())
                    || bounds.getType() != RectF.class || Modifier.isStatic(bounds.getModifiers())) return;
            hookMethod(compute, boundsHook(type, bounds));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // 其他系统界面版本仍可使用原有粗细和颜色资源。
        }
    }

    private static IMethodHook boundsHook(Class<?> type, Field bounds) {
        final int portrait = PrefsBridge.getInt("system_ui_navigation_handle_custom_width", -1);
        final int landscape = PrefsBridge.getInt("system_ui_navigation_handle_custom_width_land", -1);
        final int bottom = PrefsBridge.getInt("system_ui_navigation_handle_custom_height", 600);
        final Field width = portrait >= 0 || landscape >= 0 ? nativeWidth(type) : null;
        return new BoundsHook(bounds, width, portrait, landscape, bottom);
    }

    private record BoundsHook(Field bounds, Field width, int portrait, int landscape, int bottom) implements IMethodHook {
        @Override
        public void after(HookParam param) {
            if (!Boolean.TRUE.equals(param.getArgs()[0])) return;
            View handle = (View) param.getThisObject();
            try {
                RectF pill = (RectF) bounds.get(handle);
                int height = handle.getHeight();
                fitPill(pill, height);
                if (width == null && bottom == 600) return;
                applySize(handle, pill, height);
            } catch (IllegalAccessException ignored) {
                // 字段不可访问时跳过后续的尺寸调整。
            }
        }

        private void applySize(View handle, RectF pill, int height) throws IllegalAccessException {
            Resources res = handle.getResources();
            int orientation = res.getConfiguration().orientation;
            boolean land = orientation == Configuration.ORIENTATION_LANDSCAPE;
            if (!land && orientation != Configuration.ORIENTATION_PORTRAIT) return;
            sizePill(pill, handle.getWidth(), height, res.getDisplayMetrics().density,
                width == null ? 0f : width.getFloat(handle), land ? landscape : portrait,
                land ? 600 : 400, bottom);
        }
    }

    private static Field nativeWidth(Class<?> type) {
        try {
            Field field = findFieldIfExists(type, "mHandleWidth");
            if (field == null || field.getDeclaringClass() != type) return null;
            if (field.getType() != float.class || Modifier.isStatic(field.getModifiers())) return null;
            return field;
        } catch (RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    // 仅在系统重新计算绘制区域后调整宽度，保留按压动画的缩放比例和手势热区。
    static void sizePill(RectF pill, int width, int height, float density, float nativeWidth,
                         int widthDp, int maxWidthDp, int bottomTenths) {
        if (pill == null || pill.isEmpty() || width <= 0 || height <= 0
                || !Float.isFinite(density) || density <= 0f
                || !Float.isFinite(pill.width()) || !Float.isFinite(pill.height())) return;
        // 默认值 600 保持原位置，其余数值单位为 0.1 dp。
        if (bottomTenths != 600 && bottomTenths >= 0 && bottomTenths <= 1000 && pill.height() <= height) {
            float inset = Math.min(bottomTenths * density / 10f, height - pill.height());
            pill.offset(0f, height - inset - pill.bottom);
        }
        resizeWidth(pill, width, density, nativeWidth, widthDp, maxWidthDp);
    }

    private static void resizeWidth(RectF pill, int width, float density, float nativeWidth, int widthDp, int maxWidthDp) {
        if (widthDp < 0 || widthDp > maxWidthDp || !Float.isFinite(nativeWidth) || nativeWidth <= 0f) return;
        float center = (pill.left + pill.right) / 2f;
        float room = Math.min(center, width - center);
        if (room <= 0f) return;
        float half = Math.min(room, widthDp * density * (pill.width() / nativeWidth) / 2f);
        pill.left = center - half;
        pill.right = center + half;
    }

    // 澎湃 OS 4 同时扣除了底部占位和直径，较矮的导航栏可能裁掉提示线上沿。
    static void fitPill(RectF pill, int height) {
        if (pill == null || height <= 0 || pill.isEmpty() || pill.top >= 0) return;
        float diameter = pill.height();
        if (!Float.isFinite(diameter) || diameter > height || diameter > pill.width()) return;
        pill.offset(0f, (height - diameter) * 0.5f - pill.top);
    }
}
