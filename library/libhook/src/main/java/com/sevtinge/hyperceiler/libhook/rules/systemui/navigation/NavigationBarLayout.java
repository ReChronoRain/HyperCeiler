// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.navigation;

import android.graphics.Insets;
import android.graphics.Point;
import android.view.Display;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.WindowManager;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** 系统可能在所有旋转方向沿用竖屏导航栏高度，横屏时要按目标方向分别修正占位和窗口。 */
final class NavigationBarLayout {
    private NavigationBarLayout() {}

    static boolean landscape(int width, int height, int current, int requested) {
        if (width <= 0 || height <= 0 || width == height || current < 0 || current > 3
            || requested < 0 || requested > 3) return false;
        return ((current ^ requested) & 1) == 0 ? width > height : width < height;
    }

    static void apply(WindowManager.LayoutParams layout, Display display, int requested,
                      float density, float insetDp, float frameDp) throws ReflectiveOperationException {
        if (!supportsLayout(layout, display, requested, density, insetDp, frameDp)) return;
        Object navigation = findNavigation(layout);
        if (navigation == null) return;
        Class<?> provider = navigation.getClass();
        Object value = provider.getMethod("getInsetsSize").invoke(navigation);
        if (!(value instanceof Insets old) || old.left != 0 || old.right != 0 || old.top != 0) return;
        int inset = Math.round(density * insetDp);
        int frame = Math.round(density * frameDp);
        if (old.bottom != inset) {
            provider.getMethod("setInsetsSize", Insets.class).invoke(navigation, Insets.of(0, 0, 0, inset));
        }
        layout.height = frame;
    }

    private static boolean supportsLayout(WindowManager.LayoutParams layout, Display display, int requested,
                                          float density, float insetDp, float frameDp) {
        if (display == null || display.getDisplayId() != Display.DEFAULT_DISPLAY
            || layout.width != WindowManager.LayoutParams.MATCH_PARENT || layout.height < 0
            || (layout.gravity & Gravity.VERTICAL_GRAVITY_MASK) != Gravity.BOTTOM
            || !Float.isFinite(density) || density <= 0
            || !(insetDp >= 0 && insetDp <= 100 && frameDp >= 0 && frameDp <= 100)) return false;

        Point size = new Point();
        int current = display.getRotation();
        display.getRealSize(size);
        return display.getRotation() == current && landscape(size.x, size.y, current, requested);
    }

    private static Object findNavigation(WindowManager.LayoutParams layout) throws ReflectiveOperationException {
        // 按类型定位唯一的导航栏，保留其他手势区域。
        Field providers = WindowManager.LayoutParams.class.getField("providedInsets");
        if (!(providers.get(layout) instanceof Object[] entries)) return null;
        Object navigation = null;
        for (Object entry : entries) {
            if (entry == null) continue;
            Method type = entry.getClass().getMethod("getType");
            if (type.getReturnType() != int.class) return null;
            if ((int) type.invoke(entry) == WindowInsets.Type.navigationBars()) {
                if (navigation != null) return null;
                navigation = entry;
            }
        }
        return navigation;
    }
}
