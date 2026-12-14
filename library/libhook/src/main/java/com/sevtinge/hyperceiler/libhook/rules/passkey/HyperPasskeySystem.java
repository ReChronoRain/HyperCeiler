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
package com.sevtinge.hyperceiler.libhook.rules.passkey;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Source:
 * https://github.com/Howard20181/HyperPasskey
 * (PasskeyHook.java: hookIntentFactory / hookRequestSession)
 *
 * <p>system_server part of HyperPasskey: point the credential service at
 * Google Play services' hybrid service and OEM credential chooser UI, which
 * the China ROM otherwise does not offer. Hidden framework types are
 * reached reflectively because this project has no stubs for them.
 */
public class HyperPasskeySystem extends BaseHook {
    private static final String HYBRID_SERVICE =
        "com.google.android.gms/.auth.api.credentials.credman.service.RemoteService";
    private static final String OEM_COMPONENT =
        "com.google.android.gms/.identitycredentials.ui.CredentialChooserActivity";

    @Override
    public void init() {
        if (Build.VERSION.SDK_INT >= 35) {
            try {
                hookIntentFactory();
            } catch (Exception e) {
                XposedLog.e(TAG, getPackageName(), "hook IntentFactory failed", e);
            }
        }
        try {
            hookRequestSession();
        } catch (Exception e) {
            XposedLog.e(TAG, getPackageName(), "hook RequestSession failed", e);
        }
    }

    private void hookRequestSession() throws ReflectiveOperationException {
        ClassLoader classLoader = getClassLoader();
        Class<?> requestSession = classLoader.loadClass("com.android.server.credentials.RequestSession");
        try {
            Class<?> providerGetSession =
                classLoader.loadClass("com.android.server.credentials.ProviderGetSession");
            deoptimizeMethods(providerGetSession, "createNewSession");
            Class<?> providerCreateSession =
                classLoader.loadClass("com.android.server.credentials.ProviderCreateSession");
            deoptimizeMethods(providerCreateSession, "createNewSession");
        } catch (ClassNotFoundException e) {
            XposedLog.w(TAG, getPackageName(),
                "ProviderGetSession or ProviderCreateSession not found, skipping deoptimize", e);
        }
        Field hybridService = requestSession.getDeclaredField("mHybridService");
        // Android 15 added a trailing boolean parameter to this constructor.
        int expectedParams = Build.VERSION.SDK_INT >= 35 ? 13 : 12;
        Constructor<?> constructor = null;
        for (Constructor<?> candidate : requestSession.getDeclaredConstructors()) {
            if (candidate.getParameterCount() == expectedParams
                && candidate.getParameterTypes()[0] == Context.class) {
                constructor = candidate;
                break;
            }
        }
        if (constructor == null) {
            throw new NoSuchMethodException("RequestSession constructor with " + expectedParams + " params");
        }
        chain(constructor, chain -> {
            chain.proceed();
            PasskeyFieldUtils.setObjectField(hybridService, chain.getThisObject(), HYBRID_SERVICE);
            return null;
        });
    }

    private void hookIntentFactory() throws ReflectiveOperationException {
        ClassLoader classLoader = getClassLoader();
        Class<?> intentFactory = classLoader.loadClass("android.credentials.selection.IntentFactory");
        Class<?> builderClass =
            classLoader.loadClass("android.credentials.selection.IntentCreationResult$Builder");
        Method getOemOverrideComponentName;
        if (Build.VERSION.SDK_INT >= 36) {
            getOemOverrideComponentName = intentFactory.getDeclaredMethod(
                "getOemOverrideComponentName", Context.class, builderClass, int.class);
        } else {
            getOemOverrideComponentName = intentFactory.getDeclaredMethod(
                "getOemOverrideComponentName", Context.class, builderClass);
        }
        chain(getOemOverrideComponentName, chain -> {
            Object[] args = chain.getArgs().toArray();
            if (args.length >= 2 && args[0] instanceof Context context) {
                ComponentName oemComponentName = ComponentName.unflattenFromString(OEM_COMPONENT);
                if (oemComponentName != null) {
                    try {
                        PackageManager pm = context.getPackageManager();
                        android.content.pm.ActivityInfo info = pm.getActivityInfo(oemComponentName,
                            PackageManager.ComponentInfoFlags.of(PackageManager.MATCH_SYSTEM_ONLY));
                        boolean enabled = info.enabled;
                        int runtimeState = pm.getComponentEnabledSetting(oemComponentName);
                        if (runtimeState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                            enabled = true;
                        } else if (runtimeState == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                            enabled = false;
                        }
                        if (enabled && info.exported) {
                            Object builder = args[1];
                            builderClass.getMethod("setOemUiPackageName", String.class)
                                .invoke(builder, oemComponentName.getPackageName());
                            Class<?> usageStatusClass = classLoader.loadClass(
                                "android.credentials.selection.IntentCreationResult$OemUiUsageStatus");
                            Object success = Enum.valueOf(
                                (Class<Enum>) usageStatusClass, "SUCCESS");
                            builderClass.getMethod("setOemUiUsageStatus", usageStatusClass)
                                .invoke(builder, success);
                            return oemComponentName;
                        }
                    } catch (PackageManager.NameNotFoundException e) {
                        XposedLog.e(TAG, getPackageName(),
                            "Unable to find oem CredMan UI component: " + OEM_COMPONENT + ".", e);
                    }
                }
            }
            return chain.proceed();
        });
    }
}
