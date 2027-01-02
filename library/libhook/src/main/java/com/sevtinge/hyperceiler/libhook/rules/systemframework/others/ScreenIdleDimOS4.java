// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemframework.others;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** 只取消熄屏前的空闲调暗，保留系统的亮度上限、温度保护及正常熄屏。 */
final class ScreenIdleDimOS4 {
    private static final String MODIFIER =
        "com.android.server.display.brightness.clamper.DisplayDimModifier";
    private static final String REQUEST =
        "android.hardware.display.DisplayManagerInternal$DisplayPowerRequest";

    private ScreenIdleDimOS4() {}

    static void install() {
        Method target = resolve(BaseHook.findClassIfExists(MODIFIER), BaseHook.findClassIfExists(REQUEST));
        if (target == null) return;

        BaseHook.hookMethod(target, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.setResult(false);
            }
        });
    }

    // 只接受调暗器自身声明的方法。禁止回退到所有亮度调节器共用的基类。
    static Method resolve(Class<?> modifier, Class<?> request) {
        if (modifier == null || request == null) return null;
        Method method;
        try {
            method = modifier.getDeclaredMethod("shouldApply", request, int.class);
        } catch (NoSuchMethodException missingReason) {
            try {
                method = modifier.getDeclaredMethod("shouldApply", request);
            } catch (NoSuchMethodException unsupported) {
                return null;
            }
        }
        return method.getReturnType() == boolean.class && !Modifier.isStatic(method.getModifiers())
            ? method : null;
    }
}
