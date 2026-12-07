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
package com.sevtinge.hyperceiler.libhook.rules.systemui.other;

import android.app.Application;
import android.content.ContentResolver;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/**
 * Makes miuix Folme animations (notification shade, control center, ...) follow
 * the system "Animator duration scale".
 * <p>
 * Folme has its own time ratio, but FolmeEngine#updateRunningTime overwrites the
 * scaled average frame delta with the raw Choreographer delta, so the setting is
 * ignored. We scale the frame time ourselves: the average delta drives physics
 * (spring) eases, the scheduler's deltaT drives duration-based eases.
 * <p>
 * The SystemUI plugin ships its own copy of Folme, hence {@link #initLoader}.
 */
public class FolmeFollowAnimatorScale extends BaseHook {
    private static final String TAG = "FolmeFollowAnimatorScale";
    private static final String ENGINE = "miuix.animation.internal.FolmeEngine";
    private static final String SCHEDULER = "miuix.animation.internal.AnimScheduler";
    /** Scale 0 ("animation off") would divide by zero: finish in about one frame instead. */
    private static final float MIN_SCALE = 0.01f;

    private static volatile float sScale = 1f;
    /** The plugin may share classes with SystemUI: never hook the same engine twice. */
    private static final Set<Class<?>> sHookedEngines =
        Collections.newSetFromMap(new WeakHashMap<>());

    @Override
    public void init() {
        // runOnApplicationAttach is not reliable in SystemUI (EzXposed.initAppContext throws there).
        Application app = (Application) callStaticMethod(
            findClassIfExists("android.app.ActivityThread"), "currentApplication");
        if (app != null) {
            observeScale(app.getContentResolver()); // hot reload: onCreate already ran
        } else {
            findAndHookMethod("com.android.systemui.SystemUIApplication", "onCreate", new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    observeScale(((Application) param.getThisObject()).getContentResolver());
                }
            });
        }
        initLoader(getClassLoader());
    }

    /** Also called for the SystemUI plugin class loader. */
    public static void initLoader(ClassLoader classLoader) {
        Class<?> engine = findClassIfExists(ENGINE, classLoader);
        if (engine == null) {
            XposedLog.w(TAG, "FolmeEngine not found in " + classLoader);
            return;
        }
        synchronized (sHookedEngines) {
            if (!sHookedEngines.add(engine)) return;
        }
        final Field averageDelta;
        try {
            averageDelta = engine.getDeclaredField("mAverageDeltaNanos");
            averageDelta.setAccessible(true);
        } catch (NoSuchFieldException e) {
            XposedLog.w(TAG, "FolmeEngine.mAverageDeltaNanos not found, skip: " + e);
            return;
        }

        findAndHookMethod(engine, "updateRunningTime", long.class, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                float scale = sScale;
                if (scale == 1f) return;
                Object engineObj = param.getThisObject();
                try {
                    averageDelta.setLong(engineObj, (long) (averageDelta.getLong(engineObj) / (double) scale));
                } catch (IllegalAccessException ignored) {
                    // setAccessible(true) above.
                }
            }
        });

        findAndHookMethod(SCHEDULER, classLoader, "doAnimationFrame", long.class, long.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                float scale = sScale;
                if (scale == 1f) return;
                Object[] args = param.getArgs();
                args[1] = (long) ((long) args[1] / (double) scale);
            }
        });
    }

    private static void observeScale(ContentResolver resolver) {
        ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange) {
                updateScale(resolver);
            }
        };
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer);
        registerContentObserverHotReloadCleanup(resolver, observer);
        updateScale(resolver);
    }

    private static void updateScale(ContentResolver resolver) {
        float scale = Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        if (Float.isNaN(scale) || Float.isInfinite(scale)) scale = 1f;
        sScale = Math.max(scale, MIN_SCALE);
        XposedLog.d(TAG, "animator duration scale: " + scale);
    }
}
