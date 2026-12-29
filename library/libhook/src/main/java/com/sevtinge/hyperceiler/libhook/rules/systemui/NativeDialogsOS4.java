// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.Supplier;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** Keep SystemUI's default suppliers and avoid changing the plugin package. */
public final class NativeDialogsOS4 extends BaseHook {
    private static final String UI = "com.android.systemui.";
    private static final String VOLUME = UI + "volume.VolumeDialogComponent";
    private static final String POWER = UI + "globalactions.GlobalActionsComponent";
    private static final String EXT = UI + "statusbar.policy.ExtensionControllerImpl";
    private final boolean volume;
    private final boolean power;

    public NativeDialogsOS4(boolean volume, boolean power) {
        this.volume = volume;
        this.power = power;
    }

    @Override
    public void init() {
        if (!volume && !power) return;
        try {
            Class<?> builder = findClassIfExists(EXT + "$ExtensionBuilder");
            if (builder == null) return;
            Method plugin = builder.getDeclaredMethod("withPlugin", Class.class);
            Method defaults = builder.getDeclaredMethod("withDefault", Supplier.class);
            if (!instanceVoid(plugin) || !instanceVoid(defaults)) return;
            Class<?> volumeType = volume ? volumeType() : null;
            Class<?> powerType = power ? powerType() : null;
            if (volumeType == null && powerType == null) return;

            // Both owners register a built-in default after withPlugin. Use one
            // callback even when both switches are on. Leave all other calls alone.
            hookMethod(plugin, new IMethodHook() {
                @Override
                public void before(HookParam p) {
                    if (p.isSkipped() || p.getArgs().length != 1) return;
                    Object type = p.getArgs()[0];
                    if (type == null || (type != volumeType && type != powerType)) return;
                    boolean volumeCall = type == volumeType;
                    String owner = volumeCall ? VOLUME : POWER;
                    String method = volumeCall ? "<init>" : "start";
                    for (StackTraceElement frame : Thread.currentThread().getStackTrace()) {
                        if (owner.equals(frame.getClassName()) && method.equals(frame.getMethodName())) {
                            p.setResult(null);
                            return;
                        }
                    }
                }
            });
        } catch (ReflectiveOperationException | SecurityException | LinkageError error) {
            debugCallbackError("OS4 native dialog extension", error);
        }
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
            debugCallbackError("OS4 volume provider", error);
            return null;
        }
    }

    private Class<?> powerType() {
        try {
            Class<?> owner = findClassIfExists(POWER);
            Class<?> dialog = findClassIfExists(UI + "plugins.GlobalActions");
            Class<?> fallback = findClassIfExists(UI + "globalactions.GlobalActionsImpl");
            // The component constructor is inlined on some ROMs. Validate the
            // shared start path and its default provider instead.
            if (owner == null || !implementation(dialog, fallback)
                    || !instanceVoid(owner.getDeclaredMethod("start"))
                    || owner.getDeclaredField("mPlugin").getType() != dialog
                    || !EXT.equals(owner.getDeclaredField("mExtensionController").getType().getName())
                    || !"javax.inject.Provider".equals(owner.getDeclaredField("mGlobalActionsProvider").getType().getName())) {
                return null;
            }
            return dialog;
        } catch (ReflectiveOperationException | SecurityException | LinkageError error) {
            debugCallbackError("OS4 global actions provider", error);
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
