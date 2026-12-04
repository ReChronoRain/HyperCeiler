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
package com.sevtinge.hyperceiler.libhook.rules.home.gesture;

import android.view.View;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.appbase.mihome.HomeBaseHookNew;
import com.sevtinge.hyperceiler.libhook.appbase.mihome.Version;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import io.github.libxposed.api.XposedInterface;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

// thanks: https://github.com/HowieHChen/XiaomiHelper/blob/67c3459acd1b9b27b230f991a0cd72bfffd5aa92/app/src/main/kotlin/dev/lackluster/mihelper/hook/rules/miuihome/gesture/PredictiveBackProgress.kt
public class PredictiveBackProgress extends HomeBaseHookNew {

    private static final String GESTURE_STUB_VIEW = "com.miui.home.recents.GestureStubView";
    private static final String HOT_RELOAD_CALLBACK_CLASS_KEY = "PredictiveBackProgress.callbackClass";
    private static final float PROGRESS_THRESHOLD_DP = 412.0f;
    private static final float FALLBACK_THRESHOLD_PX = 180.0f;

    private final Object mNewHomeHookLock = new Object();
    private volatile boolean mSwipeProcessHooked = false;
    private volatile Method mBackMotionEventFactory = null;
    private volatile boolean mBackMotionEventFactoryResolved = false;

    private volatile Field mCurrXField;
    private volatile Field mCurrYField;
    private volatile Field mDownXField;
    private volatile Field mDensityField;
    private volatile Field mScreenWidthField;
    private volatile Field mGestureStubPosField;
    private volatile Field mBackControllerField;
    private volatile Field mArrowViewField;
    private volatile Field mGesturesBackCallbackField;
    private volatile Field mOuterStubField;
    private volatile Method mArrowOnSwipeProgressMethod;
    private volatile Method mControllerOnBackProgressedMethod;

    private static Field resolveField(Class<?> clazz, String fieldName) {
        Class<?> cur = clazz;
        while (cur != null && cur != Object.class) {
            try {
                Field field = cur.getDeclaredField(fieldName);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    private void initStubFields(Class<?> gestureStubViewClass) {
        mCurrXField = resolveField(gestureStubViewClass, "mCurrX");
        mCurrYField = resolveField(gestureStubViewClass, "mCurrY");
        mDownXField = resolveField(gestureStubViewClass, "mDownX");
        mDensityField = resolveField(gestureStubViewClass, "mDensity");
        mScreenWidthField = resolveField(gestureStubViewClass, "mScreenWidth");
        mGestureStubPosField = resolveField(gestureStubViewClass, "mGestureStubPos");
        mBackControllerField = resolveField(gestureStubViewClass, "mOnBackInvokedCallbackController");
        mArrowViewField = resolveField(gestureStubViewClass, "mGestureBackArrowView");
        mGesturesBackCallbackField = resolveField(gestureStubViewClass, "mGesturesBackCallback");
    }

    @Override
    public void initBase() {
        Class<?> gestureStubViewClass = findClassIfExists(GESTURE_STUB_VIEW);
        if (gestureStubViewClass == null || !hasOldBackProgressMethod(gestureStubViewClass)) {
            return;
        }
        initStubFields(gestureStubViewClass);
        findAndHookMethod(
            gestureStubViewClass,
            "onBackProgressed",
            float.class,
            float.class,
            float.class,
            float.class,
            float.class,
            int.class,
            Object.class,
            new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    param.getArgs()[2] = computeProgress(param.getThisObject());
                }
            }
        );
    }

    @Version(min = 600000000)
    private void initNewHomeHook() {
        Class<?> gestureStubViewClass = findClassIfExists(GESTURE_STUB_VIEW);
        if (gestureStubViewClass == null) {
            return;
        }
        initStubFields(gestureStubViewClass);

        Class<?> restoredCallbackClass = getHotReloadRuntimeState(HOT_RELOAD_CALLBACK_CLASS_KEY, Class.class);
        if (restoredCallbackClass != null) {
            ensureSwipeProcessHookForClass(restoredCallbackClass);
        }

        hookAllConstructors(gestureStubViewClass, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                if (mSwipeProcessHooked) return;
                Object callback = readObjectField(param.getThisObject(), mGesturesBackCallbackField, "mGesturesBackCallback");
                if (callback != null) {
                    ensureSwipeProcessHookForClass(callback.getClass());
                }
            }
        });
    }

    private boolean hasOldBackProgressMethod(Class<?> gestureStubViewClass) {
        try {
            gestureStubViewClass.getDeclaredMethod(
                "onBackProgressed",
                float.class,
                float.class,
                float.class,
                float.class,
                float.class,
                int.class,
                Object.class
            );
            return true;
        } catch (NoSuchMethodException ignored) {
            return false;
        }
    }

    private void ensureSwipeProcessHookForClass(Class<?> callbackClass) {
        if (mSwipeProcessHooked || callbackClass == null) {
            return;
        }
        synchronized (mNewHomeHookLock) {
            if (mSwipeProcessHooked) {
                return;
            }
            Method swipeProcessMethod = findSwipeProcessMethod(callbackClass);
            if (swipeProcessMethod == null) {
                return;
            }
            mOuterStubField = resolveField(callbackClass, "this$0");
            putHotReloadRuntimeState(HOT_RELOAD_CALLBACK_CLASS_KEY, callbackClass);
            XposedInterface.HookHandle handle = findAndHookMethod(callbackClass, "onSwipeProcess", float.class, new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    Object gestureStubView = readObjectField(param.getThisObject(), mOuterStubField, "this$0");
                    if (!(gestureStubView instanceof View)) {
                        return;
                    }
                    Object controller = readObjectField(gestureStubView, mBackControllerField, "mOnBackInvokedCallbackController");
                    Object backMotionEvent = newBackMotionEvent(gestureStubView, computeProgress(gestureStubView));
                    if (controller == null || backMotionEvent == null) {
                        return;
                    }
                    Object arrowView = readObjectField(gestureStubView, mArrowViewField, "mGestureBackArrowView");
                    if (arrowView != null) {
                        invokeArrowSwipeProgress(arrowView, (Float) param.getArgs()[0]);
                    }
                    invokeControllerBackProgressed(controller, backMotionEvent);
                    param.setResult(null);
                }
            });
            if (handle != null) {
                mSwipeProcessHooked = true;
            }
        }
    }

    private void invokeArrowSwipeProgress(Object arrowView, float progress) {
        Method method = mArrowOnSwipeProgressMethod;
        if (method == null) {
            method = findMethodExactIfExists(arrowView.getClass(), "onSwipeProgress", float.class);
            if (method != null) {
                method.setAccessible(true);
                mArrowOnSwipeProgressMethod = method;
            }
        }
        if (method != null) {
            try {
                method.invoke(arrowView, progress);
                return;
            } catch (Throwable ignored) {
            }
        }
        callMethod(arrowView, "onSwipeProgress", progress);
    }

    private void invokeControllerBackProgressed(Object controller, Object backMotionEvent) {
        Method method = mControllerOnBackProgressedMethod;
        if (method == null) {
            for (Method candidate : controller.getClass().getDeclaredMethods()) {
                if ("onBackProgressed".equals(candidate.getName()) && candidate.getParameterCount() == 1) {
                    candidate.setAccessible(true);
                    method = candidate;
                    mControllerOnBackProgressedMethod = candidate;
                    break;
                }
            }
        }
        if (method != null) {
            try {
                method.invoke(controller, backMotionEvent);
                return;
            } catch (Throwable ignored) {
            }
        }
        callMethod(controller, "onBackProgressed", backMotionEvent);
    }

    private Method findSwipeProcessMethod(Class<?> callbackClass) {
        for (Method method : callbackClass.getDeclaredMethods()) {
            if (!"onSwipeProcess".equals(method.getName())) {
                continue;
            }
            Class<?>[] parameterTypes = method.getParameterTypes();
            if (parameterTypes.length == 1 && parameterTypes[0] == float.class) {
                return method;
            }
        }
        return null;
    }

    private Object newBackMotionEvent(Object gestureStubView, float progress) {
        try {
            Method factory = getBackMotionEventFactory();
            if (factory == null) {
                return null;
            }
            return factory.invoke(
                null,
                readFloatField(gestureStubView, mCurrXField, "mCurrX"),
                readFloatField(gestureStubView, mCurrYField, "mCurrY"),
                progress,
                0.0f,
                0.0f,
                readIntField(gestureStubView, mGestureStubPosField, "mGestureStubPos") == 0 ? 0 : 1,
                null
            );
        } catch (Throwable throwable) {
            XposedLog.w(TAG, getPackageName(), "build BackMotionEvent failed", throwable);
            return null;
        }
    }

    private Method getBackMotionEventFactory() {
        if (mBackMotionEventFactoryResolved) {
            return mBackMotionEventFactory;
        }
        Class<?> providerClass = findClassIfExists("android.window.BackMotionEventProvider");
        if (providerClass != null) {
            for (Method method : providerClass.getDeclaredMethods()) {
                if (!Modifier.isStatic(method.getModifiers())) {
                    continue;
                }
                if (!"getInstance".equals(method.getName()) || method.getParameterCount() != 7) {
                    continue;
                }
                method.setAccessible(true);
                mBackMotionEventFactory = method;
                break;
            }
        }
        mBackMotionEventFactoryResolved = true;
        return mBackMotionEventFactory;
    }

    private float computeProgress(Object gestureStubView) {
        float distance = Math.abs(
            readFloatField(gestureStubView, mCurrXField, "mCurrX")
                - readFloatField(gestureStubView, mDownXField, "mDownX")
        );
        float threshold = resolveFullyStretchedThreshold(gestureStubView);
        return clamp(distance / threshold);
    }

    private float resolveFullyStretchedThreshold(Object gestureStubView) {
        float density = readFloatField(gestureStubView, mDensityField, "mDensity");
        int screenWidth = readIntField(gestureStubView, mScreenWidthField, "mScreenWidth");
        if (gestureStubView instanceof View view) {
            if (density <= 0.0f) {
                density = view.getResources().getDisplayMetrics().density;
            }
            if (screenWidth <= 0) {
                screenWidth = view.getResources().getDisplayMetrics().widthPixels;
            }
        }
        float progressThreshold = density > 0.0f ? density * PROGRESS_THRESHOLD_DP : FALLBACK_THRESHOLD_PX;
        if (screenWidth > 0) {
            progressThreshold = Math.min(screenWidth, progressThreshold);
        }
        return progressThreshold > 0.0f ? progressThreshold : FALLBACK_THRESHOLD_PX;
    }

    private float clamp(float value) {
        if (value < 0.0f) {
            return 0.0f;
        }
        return Math.min(value, 1.0f);
    }

    private Object readObjectField(Object target, Field cachedField, String fieldName) {
        if (cachedField != null) {
            try {
                return cachedField.get(target);
            } catch (Throwable ignored) {
            }
        }
        return getObjectField(target, fieldName);
    }

    private float readFloatField(Object target, Field cachedField, String fieldName) {
        if (cachedField != null) {
            try {
                return cachedField.getFloat(target);
            } catch (Throwable ignored) {
            }
        }
        Object value = getObjectField(target, fieldName);
        return value instanceof Number ? ((Number) value).floatValue() : 0.0f;
    }

    private int readIntField(Object target, Field cachedField, String fieldName) {
        if (cachedField != null) {
            try {
                return cachedField.getInt(target);
            } catch (Throwable ignored) {
            }
        }
        Object value = getObjectField(target, fieldName);
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }
}