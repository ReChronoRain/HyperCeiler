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
package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.tiles;

import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Nullable;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** Opens activity-launching custom QS tiles in a freeform window while leaving toggle tiles untouched. */
public class TileOpenInFreeform extends BaseHook {
    private static final String CLASS_CUSTOM_TILE =
        "com.android.systemui.qs.external.CustomTile";
    private static final String CLASS_MULTI_WINDOW_UTILS =
        "android.util.MiuiMultiWindowUtils";
    private static final String CLASS_ANIMATION_CONTROLLER =
        "com.android.systemui.animation.ActivityTransitionAnimator$Controller";
    private static final String METHOD_START_ACTIVITY_AND_COLLAPSE =
        "startActivityAndCollapse";
    private static final String METHOD_START_PI =
        "startPendingIntentMaybeDismissingKeyguard";
    private static final String FIELD_IS_TOKEN_GRANTED = "mIsTokenGranted";
    private static final String FIELD_USER_CONTEXT = "mUserContext";
    private static final String FIELD_CONTEXT = "mContext";
    private static final String FIELD_COMPONENT = "mComponent";
    private static final String FIELD_ACTIVITY_STARTER = "mActivityStarter";

    private static final Set<String> EXCLUDED_PACKAGES = Set.of(
        "com.android.systemui",
        "com.miui.home",
        "com.android.camera",
        "com.android.permissioncontroller"
    );

    @Override
    public void init() {
        Class<?> customTileClass = findClassIfExists(CLASS_CUSTOM_TILE);
        Class<?> animControllerClass = findClassIfExists(CLASS_ANIMATION_CONTROLLER);
        Class<?> multiWindowUtilsClass = findClassIfExists(CLASS_MULTI_WINDOW_UTILS);
        boolean missingClasses = customTileClass == null
            || animControllerClass == null
            || multiWindowUtilsClass == null;
        if (missingClasses) {
            return;
        }

        Method startMethod = findMethodExactIfExists(
            customTileClass,
            METHOD_START_ACTIVITY_AND_COLLAPSE,
            PendingIntent.class
        );
        if (startMethod == null) {
            return;
        }

        hookMethod(startMethod, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object[] args = param.getArgs();
                PendingIntent pendingIntent = args.length > 0 && args[0] instanceof PendingIntent pi
                    ? pi
                    : null;
                boolean handled = tryLaunchInFreeform(
                    param.getThisObject(),
                    pendingIntent,
                    animControllerClass,
                    multiWindowUtilsClass
                );
                if (handled) {
                    param.setResult(null);
                }
            }
        });
    }

    private boolean tryLaunchInFreeform(
        Object tile,
        @Nullable PendingIntent pendingIntent,
        Class<?> animControllerClass,
        Class<?> multiWindowUtilsClass
    ) {
        if (!canInterceptTileLaunch(tile, pendingIntent)) {
            return false;
        }

        Context context = resolveContext(tile);
        if (context == null || isKeyguardLocked(context)) {
            return false;
        }

        String targetPackage = resolveTargetPackage(tile, pendingIntent);
        boolean ineligiblePackage = targetPackage == null
            || targetPackage.isEmpty()
            || isExcludedPackage(context, targetPackage, multiWindowUtilsClass);
        if (ineligiblePackage) {
            return false;
        }

        Object starter = getObjectField(tile, FIELD_ACTIVITY_STARTER);
        Method startPiMethod = findStartPendingIntentMethod(starter, animControllerClass);
        if (startPiMethod == null) {
            return false;
        }

        Bundle extraOptions = buildFreeformOptionsBundle(context, targetPackage, multiWindowUtilsClass);
        if (extraOptions == null) {
            return false;
        }

        try {
            startPiMethod.invoke(starter, pendingIntent, true, null, null, null, extraOptions, null);
            XposedLog.i(TAG, getPackageName(), "TileOpenInFreeform: launch " + targetPackage + " in freeform");
            return true;
        } catch (Throwable e) {
            XposedLog.w(TAG, getPackageName(), "TileOpenInFreeform launch failed for " + targetPackage + ": " + e);
            return false;
        }
    }

    private boolean canInterceptTileLaunch(Object tile, @Nullable PendingIntent pendingIntent) {
        if (tile == null || pendingIntent == null) {
            return false;
        }
        if (!pendingIntent.isActivity()) {
            return false;
        }
        return getBooleanField(tile, FIELD_IS_TOKEN_GRANTED);
    }

    @Nullable
    private Context resolveContext(Object tile) {
        if (findFieldIfExists(tile.getClass(), FIELD_USER_CONTEXT) != null) {
            Object userCtx = getObjectField(tile, FIELD_USER_CONTEXT);
            if (userCtx instanceof Context context) {
                return context;
            }
        }
        Object ctx = getObjectField(tile, FIELD_CONTEXT);
        return ctx instanceof Context context ? context : null;
    }

    private boolean isKeyguardLocked(Context context) {
        KeyguardManager keyguardManager = context.getSystemService(KeyguardManager.class);
        return keyguardManager != null && keyguardManager.isKeyguardLocked();
    }

    @Nullable
    private String resolveTargetPackage(Object tile, PendingIntent pendingIntent) {
        String creatorPackage = pendingIntent.getCreatorPackage();
        if (creatorPackage != null && !creatorPackage.isEmpty()) {
            return creatorPackage;
        }
        Object component = getObjectField(tile, FIELD_COMPONENT);
        return component instanceof ComponentName cn ? cn.getPackageName() : null;
    }

    private boolean isExcludedPackage(
        Context context,
        String targetPackage,
        Class<?> multiWindowUtilsClass
    ) {
        if (EXCLUDED_PACKAGES.contains(targetPackage)) {
            return true;
        }
        try {
            Object blackList = callStaticMethod(multiWindowUtilsClass, "getFreeformBlackList", context);
            return blackList instanceof List<?> list && list.contains(targetPackage);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Nullable
    private Method findStartPendingIntentMethod(@Nullable Object starter, Class<?> animControllerClass) {
        if (starter == null) {
            return null;
        }
        return findMethodExactIfExists(
            starter.getClass(),
            METHOD_START_PI,
            PendingIntent.class,
            boolean.class,
            Runnable.class,
            animControllerClass,
            Intent.class,
            Bundle.class,
            String.class
        );
    }

    @Nullable
    private Bundle buildFreeformOptionsBundle(
        Context context,
        String targetPackage,
        Class<?> multiWindowUtilsClass
    ) {
        try {
            Object result = callStaticMethod(
                multiWindowUtilsClass,
                "getActivityOptions",
                context,
                targetPackage,
                true,
                false
            );
            if (!(result instanceof ActivityOptions options)) {
                return null;
            }
            callMethod(options, "setPendingIntentLaunchFlags", Intent.FLAG_ACTIVITY_NEW_TASK);
            return options.toBundle();
        } catch (Throwable e) {
            XposedLog.w(TAG, getPackageName(), "TileOpenInFreeform options failed for " + targetPackage + ": " + e);
            return null;
        }
    }
}
