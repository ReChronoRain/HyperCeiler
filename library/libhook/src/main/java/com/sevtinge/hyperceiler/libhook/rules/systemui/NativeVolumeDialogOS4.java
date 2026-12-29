// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.Supplier;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** 保留系统自带的音量面板提供者，避免更改插件组件状态。 */
public final class NativeVolumeDialogOS4 extends BaseHook {
    private static final String UI = "com.android.systemui.";
    private static final String VOLUME = UI + "volume.VolumeDialogComponent";
    private static final String EXT = UI + "statusbar.policy.ExtensionControllerImpl";

    @Override
    public void init() {
        try {
            Class<?> builder = findClassIfExists(EXT + "$ExtensionBuilder");
            if (builder == null) return;
            Method plugin = builder.getDeclaredMethod("withPlugin", Class.class);
            Method defaults = builder.getDeclaredMethod("withDefault", Supplier.class);
            if (!instanceVoid(plugin) || !instanceVoid(defaults)) return;
            Class<?> volumeType = volumeType();
            if (volumeType == null) return;

            bindVolumePlugin(plugin, volumeType);
        } catch (ReflectiveOperationException | SecurityException | LinkageError error) {
            debugCallbackError("OS4 原生音量面板扩展", error);
        }
    }

    private void bindVolumePlugin(Method plugin, Class<?> volumeType) {
        // 音量组件在注册插件后会继续注册默认实现。只跳过这一次插件注册。
        hookMethod(plugin, new IMethodHook() {
            @Override
            public void before(HookParam p) {
                if (p.isSkipped() || p.getArgs().length != 1) return;
                if (p.getArgs()[0] != volumeType) return;
                for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
                    if (VOLUME.equals(frame.getClassName()) && "<init>".equals(frame.getMethodName())) {
                        p.setResult(null);
                        return;
                    }
                }
            }
        });
    }

    private Class<?> volumeType() {
        try {
            Class<?> owner = findClassIfExists(VOLUME);
            Class<?> dialog = findClassIfExists(UI + "plugins.VolumeDialog");
            Class<?> fallback = findClassIfExists(UI + "volume.dialog.VolumeDialogPlugin");
            if (owner == null || !implementation(dialog, fallback)) return null;
            var ctors = owner.getDeclaredConstructors();
            if (ctors.length != 1 || ctors[0].getParameterCount() != 9) return null;
            var types = ctors[0].getParameterTypes();
            return types[8] == fallback && EXT.equals(types[6].getName()) ? dialog : null;
        } catch (SecurityException | LinkageError error) {
            debugCallbackError("OS4 音量面板提供者", error);
            return null;
        }
    }

    private static boolean implementation(Class<?> type, Class<?> fallback) {
        return type != null && fallback != null && type.isInterface()
            && type.isAssignableFrom(fallback) && !Modifier.isAbstract(fallback.getModifiers());
    }

    private static boolean instanceVoid(Method method) {
        return method.getReturnType() == void.class && !Modifier.isStatic(method.getModifiers());
    }
}
