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
package com.sevtinge.hyperceiler.libhook.rules.systemframework.display;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.view.Display;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.common.utils.prefs.PrefType;
import com.sevtinge.hyperceiler.common.utils.prefs.PrefsChangeObserver;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** Enforces a configurable minimum floor on active automatic screen brightness. */
public class MinAutoBrightness extends BaseHook {

    private static final String ABC_CLASS = "com.android.server.display.AutomaticBrightnessController";
    private static final String BRIGHTNESS_EVENT_CLASS =
        "com.android.server.display.brightness.BrightnessEvent";
    private static final String PREF_KEY = "prefs_key_system_framework_min_auto_brightness";
    private static final int MAX_PERCENT = 50;

    private static final float GAMMA_R = 0.5f;
    private static final float GAMMA_A = 0.17883277f;
    private static final float GAMMA_B = 0.28466892f;
    private static final float GAMMA_C = 0.55991073f;

    private volatile int mMinBrightnessPercent;
    private volatile boolean mReleased;
    private PrefsChangeObserver mObserver;
    private ContentResolver mResolver;

    @Override
    public void init() {
        Class<?> abcClass = findClassIfExists(ABC_CLASS);
        if (abcClass == null) {
            XposedLog.w(TAG, getPackageName(), "Class not found: " + ABC_CLASS);
            return;
        }
        mMinBrightnessPercent = clampPercent(PrefsBridge.getInt(PREF_KEY, 0));
        registerHotReloadCleanup(this::releaseObserver);

        IMethodHook floorHook = new IMethodHook() {
            @Override
            public void after(HookParam param) {
                applyMinimumFloor(param);
            }
        };

        findAndHookMethod(abcClass, "clampScreenBrightness", float.class, floorHook);
        Class<?> eventClass = findClassIfExists(BRIGHTNESS_EVENT_CLASS);
        if (eventClass != null) {
            findAndHookMethod(abcClass, "getAutomaticScreenBrightness", eventClass, floorHook);
        }
    }

    private void applyMinimumFloor(HookParam param) {
        if (mReleased) {
            return;
        }
        Object controller = param.getThisObject();
        if (controller == null) {
            return;
        }
        ensureObserver(controller);
        int percent = mMinBrightnessPercent;
        if (percent <= 0) {
            return;
        }
        Object resultObj = param.getResult();
        if (!(resultObj instanceof Float)) {
            return;
        }
        float brightness = (Float) resultObj;
        boolean isActivePositive = !Float.isNaN(brightness) && brightness > 0f;
        if (!isActivePositive || !isScreenOnNonDoze(controller)) {
            return;
        }
        float floor = computeFloor(controller, percent);
        if (floor > 0f && brightness < floor) {
            param.setResult(floor);
        }
    }

    private boolean isScreenOnNonDoze(Object controller) {
        try {
            int displayState = getIntField(controller, "mDisplayState");
            if (displayState != Display.STATE_ON) {
                return false;
            }
        } catch (Throwable t) {
            XposedLog.d(TAG, getPackageName(), "Unable to read mDisplayState: " + t.getMessage());
            return false;
        }
        try {
            Object dozeScale = callMethod(controller, "shouldApplyDozeScaleFactor");
            if (Boolean.TRUE.equals(dozeScale)) {
                return false;
            }
        } catch (Throwable t) {
            XposedLog.d(TAG, getPackageName(), "shouldApplyDozeScaleFactor unavailable: " + t.getMessage());
        }
        return true;
    }

    private float computeFloor(Object controller, int percent) {
        float rangeMin = readRangeBound(controller, "getCurrentBrightnessMin", "mScreenBrightnessRangeMinimum", 0f);
        float rangeMax = readNormalMax(controller);
        float maxAllowed = readAllowedMax(controller, rangeMax);
        boolean validBounds = maxAllowed > 0f && rangeMax > rangeMin;
        if (!validBounds) {
            return -1f;
        }
        float normalized = percent / 100f;
        float desiredLinear = convertGammaToLinear(normalized, rangeMin, rangeMax);
        return Math.min(desiredLinear, maxAllowed);
    }

    private float readNormalMax(Object controller) {
        float normalMax = readRangeBound(controller, "getNormalBrightnessMax", "mScreenBrightnessRangeMaximum", 1f);
        if (normalMax > 0f) {
            return normalMax;
        }
        return readRangeBound(controller, "getCurrentBrightnessMax", "mScreenBrightnessRangeMaximum", 1f);
    }

    private float readAllowedMax(Object controller, float fallbackMax) {
        try {
            Object max = callMethod(controller, "getMaxBrightness");
            if (max instanceof Float) {
                return (Float) max;
            }
        } catch (Throwable t) {
            XposedLog.d(TAG, getPackageName(), "getMaxBrightness unavailable: " + t.getMessage());
        }
        return fallbackMax;
    }

    private float readRangeBound(Object controller, String rangeMethod, String fallbackField, float defaultValue) {
        try {
            Object rangeController = getObjectField(controller, "mBrightnessRangeController");
            if (rangeController != null) {
                Object value = callMethod(rangeController, rangeMethod);
                if (value instanceof Float) {
                    return (Float) value;
                }
            }
        } catch (Throwable t) {
            XposedLog.d(TAG, getPackageName(), rangeMethod + " unavailable: " + t.getMessage());
        }
        try {
            return getFloatField(controller, fallbackField);
        } catch (Throwable t) {
            XposedLog.d(TAG, getPackageName(), fallbackField + " unavailable: " + t.getMessage());
        }
        return defaultValue;
    }

    private static float convertGammaToLinear(float val, float min, float max) {
        float ret;
        if (val <= GAMMA_R) {
            ret = (float) Math.pow(val / GAMMA_R, 2.0);
        } else {
            ret = (float) Math.exp((val - GAMMA_C) / GAMMA_A) + GAMMA_B;
        }
        return min + (max - min) * (ret / 12f);
    }

    private static int clampPercent(int percent) {
        if (percent <= 0) {
            return 0;
        }
        return Math.min(percent, MAX_PERCENT);
    }

    private synchronized void ensureObserver(Object controller) {
        if (mReleased || mObserver != null) {
            return;
        }
        Context context = (Context) getObjectField(controller, "mContext");
        if (context == null) {
            return;
        }
        Context appContext = context.getApplicationContext();
        Context target = appContext != null ? appContext : context;
        mResolver = target.getContentResolver();
        mObserver = new PrefsChangeObserver(target, new Handler(target.getMainLooper()),
            true, PrefType.Integer, PREF_KEY, 0) {
            @Override
            public void onChange(PrefType type, Uri uri, String name, Object def) {
                mMinBrightnessPercent = clampPercent(PrefsBridge.getInt(PREF_KEY, 0));
            }
        };
        mMinBrightnessPercent = clampPercent(PrefsBridge.getInt(PREF_KEY, 0));
    }

    private synchronized void releaseObserver() {
        mReleased = true;
        if (mObserver != null && mResolver != null) {
            mObserver.unregister(mResolver);
        }
        mObserver = null;
        mResolver = null;
    }
}
