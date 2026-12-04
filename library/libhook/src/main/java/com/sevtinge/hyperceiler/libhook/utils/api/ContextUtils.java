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
package com.sevtinge.hyperceiler.libhook.utils.api;

import android.annotation.SuppressLint;
import android.app.Application;
import android.content.Context;

import androidx.annotation.IntDef;
import androidx.annotation.Nullable;

import com.sevtinge.hyperceiler.common.log.AndroidLog;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.reflect.Method;

@SuppressLint({"PrivateApi", "SoonBlockedPrivateApi", "DiscouragedPrivateApi"})
public class ContextUtils {
    @IntDef(value = {
            FLAG_ALL,
            FLAG_CURRENT_APP,
            FlAG_ONLY_ANDROID
    })
    @Retention(RetentionPolicy.SOURCE)
    public @interface Duration {
    }

    private static final String TAG = "HyperCeiler";
    private static final long WAIT_TIMEOUT_MS = 10000L;
    private static final long WAIT_POLL_INTERVAL_MS = 50L;

    // 尝试全部
    public static final int FLAG_ALL = 0;
    // 仅获取当前应用
    public static final int FLAG_CURRENT_APP = 1;
    // 获取 Android 系统
    public static final int FlAG_ONLY_ANDROID = 2;

    private static volatile boolean sMethodsResolved = false;
    private static Method sCurrentApplicationMethod;
    private static Method sCurrentActivityThreadMethod;
    private static Method sGetSystemContextMethod;
    private static Method sGetSystemUiContextMethod;

    private static void ensureMethodsResolved() {
        if (sMethodsResolved) return;
        synchronized (ContextUtils.class) {
            if (sMethodsResolved) return;
            try {
                Class<?> clz = Class.forName("android.app.ActivityThread");
                Method currentApp = clz.getDeclaredMethod("currentApplication");
                currentApp.setAccessible(true);
                sCurrentApplicationMethod = currentApp;

                Method currentThread = clz.getDeclaredMethod("currentActivityThread");
                currentThread.setAccessible(true);
                sCurrentActivityThreadMethod = currentThread;

                Method getSysCtx = clz.getDeclaredMethod("getSystemContext");
                getSysCtx.setAccessible(true);
                sGetSystemContextMethod = getSysCtx;

                try {
                    Method getSysUiCtx = clz.getDeclaredMethod("getSystemUiContext");
                    getSysUiCtx.setAccessible(true);
                    sGetSystemUiContextMethod = getSysUiCtx;
                } catch (Throwable ignored) {
                }
            } catch (Throwable e) {
                AndroidLog.e(TAG, "ensureMethodsResolved: ", e);
            }
            sMethodsResolved = true;
        }
    }

    public static Context getContext(@Duration int flag) {
        try {
            Context context = getContextInternal(flag);
            if (context == null) {
                AndroidLog.e(TAG, "getContext: Context is null (flag=" + flag + ")");
            }
            return context;
        } catch (Throwable e) {
            AndroidLog.e(TAG, "getContext: ", e);
            return null;
        }
    }

    public static Context getContextNoError(@Duration int flag) {
        try {
            return getContextInternal(flag);
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * 循环获取当前应用的 Context 为了防止过早获取导致的 null.
     *
     * @param iContext 回调获取 Context
     * @author 焕晨HChen
     */
    public static void getWaitContext(IContext iContext, boolean isSystem) {
        int flag = isSystem ? FlAG_ONLY_ANDROID : FLAG_CURRENT_APP;
        Context immediate = getContextNoError(flag);
        if (immediate != null) {
            ThreadPoolManager.getInstance().submit(() -> iContext.hadContext(immediate));
            return;
        }
        ThreadPoolManager.getInstance().submit(() -> {
            Context context = getContextNoError(flag);
            if (context == null) {
                long deadline = System.currentTimeMillis() + WAIT_TIMEOUT_MS;
                while (context == null && System.currentTimeMillis() < deadline) {
                    try {
                        Thread.sleep(WAIT_POLL_INTERVAL_MS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    context = getContextNoError(flag);
                }
            }
            iContext.hadContext(context);
        });
    }

    public interface IContext {
        void hadContext(@Nullable Context context);
    }

    @Nullable
    private static Context getContextInternal(int flag) throws Throwable {
        ensureMethodsResolved();
        switch (flag) {
            case FLAG_ALL -> {
                Context ctx = currentApp();
                return ctx != null ? ctx : android();
            }
            case FLAG_CURRENT_APP -> {
                return currentApp();
            }
            case FlAG_ONLY_ANDROID -> {
                return android();
            }
            default -> throw new IllegalArgumentException("Unexpected flag: " + flag);
        }
    }

    @Nullable
    private static Context currentApp() throws Throwable {
        Method m = sCurrentApplicationMethod;
        if (m == null) return null;
        return (Application) m.invoke(null);
    }

    @Nullable
    private static Context android() throws Throwable {
        Method currentThread = sCurrentActivityThreadMethod;
        Method getSysCtx = sGetSystemContextMethod;
        if (currentThread == null || getSysCtx == null) return null;
        Object at = currentThread.invoke(null);
        if (at == null) return null;
        Context context = (Context) getSysCtx.invoke(at);
        if (context == null && sGetSystemUiContextMethod != null) {
            context = (Context) sGetSystemUiContextMethod.invoke(at);
        }
        return context;
    }

}
