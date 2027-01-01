/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */

package com.sevtinge.hyperceiler.libhook.rules.powerkeeper;

import static com.sevtinge.hyperceiler.libhook.base.BaseHook.deoptimize;

import android.os.Bundle;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Method;
import java.util.List;

import io.github.libxposed.api.XposedInterface;

/**
 * Source:
 * https://github.com/Howard20181/HyperOS_FCM_Live/blob/main/HyperFCMLive/src/main/java/io/github/howard20181/hyperos/fcmlive/Hooker.java
 */
public class GmsDozeFix extends BaseHook {
    private static final String GMS_PACKAGE_NAME = "com.google.android.gms";

    private static final String[] GMS_OBSERVER_METHODS = new String[]{
        "updateGmsNetWork",
        "updateGmsAlarm",
        "updateGoogleReletivesWakelock"
    };

    private static final XposedInterface.Hooker FORCE_TRUE_HOOKER = chain -> {
        Object[] args = chain.getArgs().toArray();
        if (args.length > 0) {
            args[0] = true;
        }
        return chain.proceed(args);
    };

    private static final XposedInterface.Hooker FORCE_FALSE_HOOKER = chain -> {
        Object[] args = chain.getArgs().toArray();
        if (args.length > 0) {
            args[0] = false;
        }
        return chain.proceed(args);
    };

    @Override
    public void init() {
        hookGmsObserver();
        hookGlobalFeatureConfigureHelper();
    }

    private void hookGmsObserver() {
        hookNetdExecutor();

        Class<?> gmsObserverClass = findClassIfExists("com.miui.powerkeeper.utils.GmsObserver");
        if (gmsObserverClass == null) return;

        int hookedCount = 0;
        for (String methodName : GMS_OBSERVER_METHODS) {
            if (hookObserverMethod(gmsObserverClass, methodName, FORCE_FALSE_HOOKER)) {
                hookedCount++;
            }
        }
        // HyperOS 4 replaces the legacy GmsObserver callbacks with reachability
        // notifications forwarded to IGreezeManager#updateGmsNetStatus.
        if (hookObserverMethod(gmsObserverClass, "onGoogleReachabilityChanged", FORCE_TRUE_HOOKER)) {
            hookedCount++;
        }
        if (hookObserverMethod(gmsObserverClass, "updateFrameworkGmsNetStatus", FORCE_FALSE_HOOKER)) {
            hookedCount++;
        }
        if (hookedCount == 0) {
            XposedLog.w(TAG, getPackageName(), "No supported GMS observer methods found in GmsObserver");
        }
    }

    private void hookNetdExecutor() {
        Class<?> netdExecutorClass = findClassIfExists("com.miui.powerkeeper.utils.NetdExecutor");
        if (netdExecutorClass == null) return;

        boolean hooked = false;
        try {
            Method initGmsChainMethod = netdExecutorClass.getDeclaredMethod(
                "initGmsChain", String.class, int.class, String.class);
            chain(initGmsChainMethod, chain -> {
                Object[] args = chain.getArgs().toArray();
                args[2] = "ACCEPT";
                return chain.proceed(args);
            });
            deoptimize(initGmsChainMethod);
            hooked = true;
        } catch (NoSuchMethodException ignored) {
        } catch (Throwable t) {
            XposedLog.e(TAG, getPackageName(), "Hook failed in initGmsChain", t);
        }

        // HyperOS 4 replaced NetdExecutor#initGmsChain with setGmsDnsBlockerState(uid, deny).
        try {
            Method setGmsDnsBlockerStateMethod = netdExecutorClass.getDeclaredMethod(
                "setGmsDnsBlockerState", int.class, boolean.class);
            chain(setGmsDnsBlockerStateMethod, chain -> {
                Object[] args = chain.getArgs().toArray();
                if (args.length > 1) {
                    args[1] = false;
                }
                return chain.proceed(args);
            });
            deoptimize(setGmsDnsBlockerStateMethod);
            hooked = true;
        } catch (NoSuchMethodException ignored) {
        } catch (Throwable t) {
            XposedLog.e(TAG, getPackageName(), "Hook failed in setGmsDnsBlockerState", t);
        }

        if (!hooked) {
            XposedLog.w(TAG, getPackageName(),
                "Skip missing methods: NetdExecutor#initGmsChain / setGmsDnsBlockerState");
        }
    }

    @SuppressWarnings("unchecked")
    private void hookGlobalFeatureConfigureHelper() {
        Class<?> helperClass = findClassIfExists(
            "com.miui.powerkeeper.provider.GlobalFeatureConfigureHelper");
        if (helperClass == null) return;

        try {
            Method getDozeWhiteListAppsMethod = helperClass.getDeclaredMethod(
                "getDozeWhiteListApps", Bundle.class);
            chain(getDozeWhiteListAppsMethod, chain -> {
                Object result = chain.proceed();
                if (result instanceof List<?>) {
                    List<String> whiteList = (List<String>) result;
                    if (!whiteList.contains(GMS_PACKAGE_NAME)) {
                        whiteList.add(GMS_PACKAGE_NAME);
                    }
                }
                return result;
            });
        } catch (NoSuchMethodException e) {
            XposedLog.w(TAG, getPackageName(),
                "Skip missing method: GlobalFeatureConfigureHelper#getDozeWhiteListApps", e);
        } catch (Throwable t) {
            XposedLog.e(TAG, getPackageName(), "Hook failed in getDozeWhiteListApps", t);
        }
    }

    private boolean hookObserverMethod(
        Class<?> observerClass, String methodName, XposedInterface.Hooker hooker
    ) {
        try {
            Method method = observerClass.getDeclaredMethod(methodName, boolean.class);
            chain(method, hooker);
            deoptimize(method);
            return true;
        } catch (NoSuchMethodException ignored) {
            return false;
        } catch (Throwable t) {
            XposedLog.e(TAG, getPackageName(), "Hook failed in " + methodName, t);
            return false;
        }
    }
}
