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
package com.sevtinge.hyperceiler.libhook.rules.camera;

import android.app.Activity;
import android.os.Bundle;
import android.view.Window;
import android.view.WindowManager;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class MaxScreenBrightness extends BaseHook {
    private Method mGetHaloBrightnessMethod;

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        // The front fill light is independent of the activity lifecycle.
        mGetHaloBrightnessMethod = optionalMember("GetHaloBrightness", bridge ->
            bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                .usingNumbers(0, -1.0f, 204).paramTypes(int.class)
            )).singleOrNull());
        return true;
    }

    @Override
    public void init() {
        Class<?> camera = findClassIfExists("com.android.camera.Camera");
        Class<?> legacy = findClassIfExists("com.android.camera.ActivityBase");
        Class<?> target = camera != null ? camera : legacy;
        if (target == null || !Activity.class.isAssignableFrom(target)) return;

        // Camera 6.6 and 6.7 moved all four overrides to Camera's obfuscated
        // direct parent. Never walk into Activity or a shared library superclass.
        Class<?> owner = legacy != null && legacy.isAssignableFrom(target)
            ? legacy : target.getSuperclass();
        if (owner == null || !owner.getName().startsWith("com.android.camera.")
            || !Activity.class.isAssignableFrom(owner)) return;

        Method[] lifecycle;
        try {
            lifecycle = new Method[]{
                owner.getDeclaredMethod("onCreate", Bundle.class),
                owner.getDeclaredMethod("onStart"),
                owner.getDeclaredMethod("onRestart"),
                owner.getDeclaredMethod("onResume")
            };
        } catch (NoSuchMethodException | SecurityException | LinkageError missing) {
            return;
        }
        for (Method method : lifecycle) {
            if (method.getReturnType() != void.class || Modifier.isStatic(method.getModifiers())
                || Modifier.isAbstract(method.getModifiers())) return;
        }

        IMethodHook refresh = new IMethodHook() {
            @Override
            public void after(HookParam param) {
                if (!param.isSkipped() && !param.getHasThrowable()) {
                    applyBrightness(target, param.getThisObject());
                }
            }
        };
        for (Method method : lifecycle) hookMethod(method, refresh);

        findAndHookMethod(Window.class, "setAttributes", WindowManager.LayoutParams.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                if (!(param.getThisObject() instanceof Window window)
                    || !(param.getArgs()[0] instanceof WindowManager.LayoutParams attrs)) return;
                // Dialogs can share their host's context but have a different window.
                if (cameraWindow(target, window.getContext()) == window) {
                    attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL;
                }
            }
        });
        hookFillLight(target);
    }

    private void hookFillLight(Class<?> target) {
        Method halo = mGetHaloBrightnessMethod;
        if (halo == null || Modifier.isStatic(halo.getModifiers())) return;
        Method getter;
        try {
            getter = halo.getDeclaringClass().getMethod("getActivity");
        } catch (NoSuchMethodException | SecurityException | LinkageError missing) {
            return;
        }
        if (Modifier.isStatic(getter.getModifiers())
            || !Activity.class.isAssignableFrom(getter.getReturnType())) return;
        hookMethod(halo, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                if (param.isSkipped() || param.getHasThrowable()) return;
                try {
                    applyBrightness(target, getter.invoke(param.getThisObject()));
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    debugCallbackError("Camera fill light", failure);
                }
            }
        });
    }

    private static Window cameraWindow(Class<?> target, Object host) {
        if (!(host instanceof Activity activity) || !target.isInstance(host)
            || activity.isFinishing() || activity.isDestroyed()) return null;
        return activity.getWindow();
    }

    private static void applyBrightness(Class<?> target, Object host) {
        Window window = cameraWindow(target, host);
        if (window == null) return;
        WindowManager.LayoutParams attrs = window.getAttributes();
        if (attrs == null || attrs.screenBrightness == WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL) return;
        attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL;
        window.setAttributes(attrs);
    }
}
