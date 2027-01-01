// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui;

import android.graphics.Outline;
import android.view.View;
import android.view.ViewOutlineProvider;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

final class QSTileShape implements IMethodHook {
    private final Field icon;
    private final float radius;

    private QSTileShape(Field icon, float radius) {
        this.icon = icon;
        this.radius = radius;
    }

    static void install(Class<?> type, float radius) {
        try {
            Field icon = BaseHook.findFieldIfExists(type, "icon");
            Field state = BaseHook.findFieldIfExists(type, "state");
            if (icon == null || state == null || !View.class.isAssignableFrom(icon.getType())) return;
            Method blend = type.getDeclaredMethod("applyBlendColor", state.getType(), boolean.class);
            if (blend.getReturnType() == void.class) {
                BaseHook.hookMethod(blend, new QSTileShape(icon, radius));
            }
        } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
            // 旧版插件没有混合材质入口，继续沿用原来的背景圆角设置。
        }
    }

    @Override
    public void after(HookParam param) {
        try {
            Object tile = param.getThisObject();
            if (!(icon.get(tile) instanceof View view)) return;
            ViewOutlineProvider original = view.getOutlineProvider();
            if (original == null) return;
            if (ordinary(tile, param.getArgs()[0])) {
                if (!(original instanceof TileOutline)) {
                    view.setOutlineProvider(new TileOutline(original, radius));
                }
            } else if (original instanceof TileOutline shape) {
                view.setOutlineProvider(shape.original);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // 视图未绑定或插件字段变化时保留系统轮廓。
        }
    }

    private static boolean ordinary(Object tile, Object state) {
        return state != null && !BaseHook.getBooleanField(tile, "card")
                && !BaseHook.getBooleanField(tile, "isDetailTile")
                && BaseHook.getIntField(state, "activeBgColor") != 1;
    }

    // OS4 未点亮的磁贴依赖混合材质绘制底板。只调整图标轮廓，让系统继续绘制底色、描边和切换动画。
    private static final class TileOutline extends ViewOutlineProvider {
        private final ViewOutlineProvider original;
        private final float radius;

        TileOutline(ViewOutlineProvider original, float radius) {
            this.original = original;
            this.radius = radius;
        }

        @Override
        public void getOutline(View view, Outline outline) {
            outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            outline.setAlpha(0f);
        }
    }
}
