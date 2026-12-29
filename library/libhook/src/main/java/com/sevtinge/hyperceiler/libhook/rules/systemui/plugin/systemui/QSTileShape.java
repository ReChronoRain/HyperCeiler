// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

final class QSTileShape implements IMethodHook {
    private final Field state;

    private QSTileShape(Field state) {
        this.state = state;
    }

    static void install(Class<?> type) {
        try {
            Method blend = type.getDeclaredMethod("getApplyBlendStyle");
            if (blend.getReturnType() != boolean.class) return;
            // 沿用原有字段查找器，安装时绑定一次，避免误用父类的同名状态。
            Field state = BaseHook.findFieldIfExists(type, "state");
            if (state == null || state.getDeclaringClass() != type) return;
            BaseHook.hookMethod(blend, new QSTileShape(state));
        } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
            // 旧版插件没有混合背景入口，继续沿用原来的圆角设置。
        }
    }

    @Override
    public void after(HookParam param) {
        if (!Boolean.TRUE.equals(param.getResult())) return;
        try {
            Object view = param.getThisObject();
            Object current = state.get(view);
            // 大卡、详情磁贴及使用专用底色的磁贴保留原有背景。
            if (current != null && !BaseHook.getBooleanField(view, "card")
                    && !BaseHook.getBooleanField(view, "isDetailTile")
                    && BaseHook.getIntField(current, "activeBgColor") != 1) {
                param.setResult(false);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // 插件字段不匹配或视图尚未绑定时，不改动原始结果。
        }
    }
}
