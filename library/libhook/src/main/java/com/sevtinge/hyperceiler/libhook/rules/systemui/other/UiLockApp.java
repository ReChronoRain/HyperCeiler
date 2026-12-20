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
package com.sevtinge.hyperceiler.libhook.rules.systemui.other;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad;

import android.app.ActivityManager;
import android.app.Application;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.database.ContentObserver;
import android.os.Handler;
import android.provider.Settings;
import android.view.SurfaceControl;
import android.view.View;
import android.widget.FrameLayout;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;

/**
 * @author 焕晨HChen
 * @co-author LingQiqi & Codex(GPT-5.3-Codex)
 */
public class UiLockApp extends BaseHook {
    private static final String SETTING_KEY_LOCK_APP = "key_lock_app";
    private static final String SETTING_HIDE_GESTURE_LINE = "hide_gesture_line";
    private static final String STOP_SCREEN_PINNING_TAG = "stopScreenPinning";
    private static final String STATE_CONTEXT = "UiLockApp.context";
    private static final String STATE_STATUS_BAR_VIEW = "UiLockApp.statusBarView";

    private static final long SYSUI_STATE_OVERVIEW_DISABLED = 128L;
    private static final long SYSUI_STATE_HOME_DISABLED = 256L;
    private static final long SYSUI_STATE_SEARCH_DISABLED = 1024L;
    private static final long LOCK_TASK_DISABLE_SYSUI_FLAGS =
        SYSUI_STATE_OVERVIEW_DISABLED | SYSUI_STATE_HOME_DISABLED | SYSUI_STATE_SEARCH_DISABLED;

    private static final String[] STATUS_BAR_WINDOW_CONTROLLER_CLASS_CANDIDATES = new String[] {
        "com.android.systemui.statusbar.window.StatusBarWindowControllerImpl",
        "com.android.systemui.statusbar.window.StatusBarWindowController"
    };
    private static final String[] GESTURE_HANDLE_CLASS_CANDIDATES = new String[] {
        "com.android.systemui.navigationbar.gestural.NavigationHandle",
        "com.android.systemui.navigationbar.gestural.QuickswitchOrientedNavHandle",
        "com.android.systemui.navigationbar.views.NavigationHandle",
        "com.android.systemui.navigationbar.gestural.GestureHandleView",
        "com.android.systemui.navigationbar.gestural.HomeHandle"
    };
    private static final String[] NAVIGATION_BAR_CLASS_CANDIDATES = new String[] {
        "com.android.systemui.navigationbar.views.NavigationBar",
        "com.android.systemui.navigationbar.NavigationBar"
    };
    private static final String[] TASKBAR_DELEGATE_CLASS_CANDIDATES = new String[] {
        "com.android.systemui.navigationbar.TaskbarDelegate"
    };
    private static final String[] LAUNCHER_PROXY_CLASS_CANDIDATES = new String[] {
        "com.android.systemui.LauncherProxyService",
        "com.android.systemui.recents.LauncherProxyService"
    };
    private static final String[] LAUNCHER_PROXY_BINDER_CLASS_CANDIDATES = new String[] {
        "com.android.systemui.LauncherProxyService$1",
        "com.android.systemui.recents.LauncherProxyService$1"
    };
    private static final String[] WINDOW_DECORATION_CLASS_CANDIDATES = new String[] {
        "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.MiuiWindowDecoration",
        "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.MiuiBaseWindowDecoration"
    };
    private static final String[] DOT_VIEW_CLASS_CANDIDATES = new String[] {
        "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationDotView",
        "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.MiuiDotView",
        "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.MiuiDecorationRootView"
    };
    private static final String[] DECORATION_DOT_CLASS_CANDIDATES = new String[] {
        "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationDot"
    };
    private static final String CLASS_MIUI_DECORATION_BASE =
        "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationBase";

    private boolean mObserverRegistered = false;
    private View mStatusBarView;
    private volatile Boolean mLastLockedState = null;

    private final List<WeakReference<View>> mGestureHandleViews = new ArrayList<>();
    private final List<WeakReference<Object>> mNavigationBars = new ArrayList<>();
    private final List<WeakReference<Object>> mTaskbarDelegates = new ArrayList<>();
    private final List<WeakReference<Object>> mLauncherProxyServices = new ArrayList<>();
    private final List<WeakReference<Object>> mWindowDecorations = new ArrayList<>();
    private final Map<View, Integer> mHandleVisibilityBackup = new WeakHashMap<>();
    private final Map<View, Float> mHandleAlphaBackup = new WeakHashMap<>();

    @Override
    public void init() {
        Context restoredContext = getHotReloadRuntimeState(STATE_CONTEXT, Context.class);
        View restoredStatusBarView = getHotReloadRuntimeState(STATE_STATUS_BAR_VIEW, View.class);
        if (restoredStatusBarView != null) {
            mStatusBarView = restoredStatusBarView;
        }
        if (restoredContext != null) {
            registerObserverIfNeeded(restoredContext);
            updateStatusBarVisibility(restoredContext);
        }

        hookApplicationOnCreate();

        for (String className : STATUS_BAR_WINDOW_CONTROLLER_CLASS_CANDIDATES) {
            hookStatusBarWindowControllerClass(className);
        }
        for (String className : GESTURE_HANDLE_CLASS_CANDIDATES) {
            hookGestureHandleClass(className);
        }
        for (String className : NAVIGATION_BAR_CLASS_CANDIDATES) {
            hookNavigationBarClass(className);
        }
        for (String className : TASKBAR_DELEGATE_CLASS_CANDIDATES) {
            hookTaskbarDelegateClass(className);
        }
        for (String className : WINDOW_DECORATION_CLASS_CANDIDATES) {
            hookWindowDecorationClass(className);
        }
        for (String className : DOT_VIEW_CLASS_CANDIDATES) {
            hookDotViewClass(className);
        }
        for (String className : DECORATION_DOT_CLASS_CANDIDATES) {
            hookDecorationDotClass(className);
        }
        if (isPad()) {
            hookLauncherProxyStopScreenPinning();
            hookLauncherProxySysUiFlags();
        }
    }

    /**
     * 意外重启后 ATMS 的 lock task 状态必然清零，但 key_lock_app 是持久化设置会残留，
     * 导致 SystemUI 把系统误判为锁定中（状态栏/手势条被隐藏、手势被禁用），无法退出。
     * 这里以框架真实状态为准：非 NONE（包括 LOCKED 与 PINNED）不动，NONE 则清掉残留设置。
     */
    private void reconcileStaleLockState(Context context) {
        if (context == null || getLockApp(context) == -1) return;
        try {
            ActivityManager activityManager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (activityManager == null) return;
            int lockTaskState = activityManager.getLockTaskModeState();
            if (lockTaskState != ActivityManager.LOCK_TASK_MODE_NONE) return;
            XposedLog.d(TAG, "clear stale lock state after reboot, lockTaskState=" + lockTaskState);
            Settings.Global.putInt(context.getContentResolver(), SETTING_KEY_LOCK_APP, -1);
            Settings.Global.putInt(context.getContentResolver(), SETTING_HIDE_GESTURE_LINE, 0);
            if (Boolean.TRUE.equals(mLastLockedState)) {
                updateStatusBarVisibility(context);
            }
        } catch (Throwable e) {
            XposedLog.w(TAG, "reconcileStaleLockState E: " + e);
        }
    }

    private void hookApplicationOnCreate() {
        ApplicationInfo appInfo = getLpparam().getApplicationInfo();
        String className = appInfo != null && appInfo.className != null
            ? appInfo.className : "com.android.systemui.SystemUIApplication";
        Class<?> applicationClass = findClassIfExists(className);
        if (applicationClass == null || !Application.class.isAssignableFrom(applicationClass)) return;

        var onCreate = findMethodExactIfExists(applicationClass, "onCreate", new Class<?>[0]);
        if (onCreate == null || onCreate.getDeclaringClass() == Application.class) return;

        chain(onCreate, invocation -> {
            Object result = invocation.proceed();
            if (applicationClass.isInstance(invocation.getThisObject())) {
                Application application = (Application) invocation.getThisObject();
                try {
                    Context appContext = application.getApplicationContext();
                    reconcileStaleLockState(appContext);
                    registerObserverIfNeeded(appContext);
                } catch (Throwable e) {
                    XposedLog.w(TAG, "SystemUI application onCreate hook E: " + e);
                }
            }
            return result;
        });
    }

    private void hookStatusBarWindowControllerClass(String className) {
        Class<?> controllerClass = findClassIfExists(className);
        if (controllerClass == null || controllerClass.isInterface()) return;

        chainAllConstructors(controllerClass, new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                Object result = chain.proceed();
                try {
                    Context context = (Context) getObjectField(chain.getThisObject(), "mContext");
                    if (context == null) return result;

                    Object statusBarWindowView = getObjectField(chain.getThisObject(), "mStatusBarWindowView");
                    if (statusBarWindowView instanceof FrameLayout) {
                        mStatusBarView = (FrameLayout) statusBarWindowView;
                        putHotReloadRuntimeState(STATE_STATUS_BAR_VIEW, mStatusBarView);
                    }
                    registerObserverIfNeeded(context);
                    if (Boolean.TRUE.equals(mLastLockedState)) {
                        updateStatusBarVisibility(context);
                    }
                } catch (Throwable e) {
                    XposedLog.w(TAG, "StatusBarWindowController hook E: " + e);
                }
                return result;
            }
        });
    }

    private void hookGestureHandleClass(String className) {
        Class<?> gestureHandleClass = findClassIfExists(className);
        if (gestureHandleClass == null) return;

        chainAllConstructors(gestureHandleClass, new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                Object result = chain.proceed();
                if (chain.getThisObject() instanceof View handleView) {
                    registerGestureHandleView(handleView);
                }
                return result;
            }
        });

        chainAllMethods(gestureHandleClass, "setVisibility", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (!(chain.getThisObject() instanceof View handleView)) return chain.proceed();
                if (!isLocked(handleView)) return chain.proceed();
                Object[] args = chain.getArgs().toArray();
                args[0] = View.GONE;
                return chain.proceed(args);
            }
        });

        chainAllMethods(gestureHandleClass, "setAlpha", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (!(chain.getThisObject() instanceof View handleView)) return chain.proceed();
                if (!isLocked(handleView)) return chain.proceed();
                Object[] args = chain.getArgs().toArray();
                args[0] = 0f;
                return chain.proceed(args);
            }
        });

        chainAllMethods(gestureHandleClass, "onDraw", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (!(chain.getThisObject() instanceof View handleView)) return chain.proceed();
                if (!isLocked(handleView)) return chain.proceed();
                return null;
            }
        });
    }

    private void registerGestureHandleView(View view) {
        for (WeakReference<View> reference : mGestureHandleViews) {
            if (reference.get() == view) return;
        }
        mGestureHandleViews.add(new WeakReference<>(view));
        Context context = view.getContext();
        if (context == null) return;
        registerObserverIfNeeded(context);
        updateGestureHandleVisibility(getLockApp(context) != -1);
    }

    private void hookNavigationBarClass(String className) {
        Class<?> navigationBarClass = findClassIfExists(className);
        if (navigationBarClass == null) return;

        chainAllConstructors(navigationBarClass, new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                Object result = chain.proceed();
                registerNavigationBar(chain.getThisObject());
                return result;
            }
        });

        chainAllMethods(navigationBarClass, "updateScreenPinningGestures", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                registerNavigationBar(chain.getThisObject());
                return chain.proceed();
            }
        });

        if (isPad()) {
            chainAllMethods(navigationBarClass, "onLongPressNavigationButtons", new XposedInterface.Hooker() {
                @Override
                public Object intercept(XposedInterface.Chain chain) throws Throwable {
                    if (isLocked(chain.getThisObject())) {
                        return true;
                    }
                    return chain.proceed();
                }
            });
        }
    }

    private void registerNavigationBar(Object navigationBar) {
        if (navigationBar == null) return;
        for (WeakReference<Object> reference : mNavigationBars) {
            if (reference.get() == navigationBar) return;
        }
        mNavigationBars.add(new WeakReference<>(navigationBar));
    }

    private void hookTaskbarDelegateClass(String className) {
        Class<?> taskbarDelegateClass = findClassIfExists(className);
        if (taskbarDelegateClass == null) return;

        chainAllConstructors(taskbarDelegateClass, new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                Object result = chain.proceed();
                registerTaskbarDelegate(chain.getThisObject());
                return result;
            }
        });
    }

    private void registerTaskbarDelegate(Object taskbarDelegate) {
        if (taskbarDelegate == null) return;
        for (WeakReference<Object> reference : mTaskbarDelegates) {
            if (reference.get() == taskbarDelegate) return;
        }
        mTaskbarDelegates.add(new WeakReference<>(taskbarDelegate));
        Context context = resolveContext(taskbarDelegate);
        if (context != null) {
            registerObserverIfNeeded(context);
        }
    }

    private void hookLauncherProxyStopScreenPinning() {
        Class<?> launcherProxyClass = null;
        for (String candidate : LAUNCHER_PROXY_BINDER_CLASS_CANDIDATES) {
            launcherProxyClass = findClassIfExists(candidate);
            if (launcherProxyClass != null) break;
        }
        if (launcherProxyClass == null) return;

        chainAllMethods(launcherProxyClass, "verifyCallerAndClearCallingIdentityPostMain", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                Object[] args = chain.getArgs().toArray();
                if (isStopScreenPinningCall(args)) {
                    Context context = resolveContext(chain.getThisObject());
                    if (context != null && getLockApp(context) != -1) {
                        XposedLog.d(TAG, "block LauncherProxyService.stopScreenPinning while locked");
                        return null;
                    }
                }
                return chain.proceed();
            }
        });
    }

    private boolean isStopScreenPinningCall(Object[] args) {
        if (args.length > 0 && STOP_SCREEN_PINNING_TAG.equals(args[0])) {
            return true;
        }
        return args.length > 1 && STOP_SCREEN_PINNING_TAG.equals(args[1]);
    }

    private void hookLauncherProxySysUiFlags() {
        Class<?> proxyServiceClass = null;
        for (String candidate : LAUNCHER_PROXY_CLASS_CANDIDATES) {
            proxyServiceClass = findClassIfExists(candidate);
            if (proxyServiceClass != null) break;
        }
        if (proxyServiceClass == null) return;

        chainAllConstructors(proxyServiceClass, new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                Object result = chain.proceed();
                registerLauncherProxyService(chain.getThisObject());
                return result;
            }
        });

        chainAllMethods(proxyServiceClass, "notifySystemUiStateFlags", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                registerLauncherProxyService(chain.getThisObject());
                Object[] args = chain.getArgs().toArray();
                if (args.length >= 2 && args[1] instanceof Long flags && isLocked(chain.getThisObject())) {
                    args[1] = flags | LOCK_TASK_DISABLE_SYSUI_FLAGS;
                    return chain.proceed(args);
                }
                return chain.proceed();
            }
        });
    }

    private void registerLauncherProxyService(Object proxyService) {
        if (proxyService == null) return;
        synchronized (mLauncherProxyServices) {
            for (WeakReference<Object> reference : mLauncherProxyServices) {
                if (proxyService.equals(reference.get())) return;
            }
            mLauncherProxyServices.add(new WeakReference<>(proxyService));
        }
    }

    private void refreshLauncherProxySysUiFlags() {
        List<Object> targets = new ArrayList<>();
        synchronized (mLauncherProxyServices) {
            Iterator<WeakReference<Object>> iterator = mLauncherProxyServices.iterator();
            while (iterator.hasNext()) {
                Object proxyService = iterator.next().get();
                if (proxyService == null) {
                    iterator.remove();
                    continue;
                }
                targets.add(proxyService);
            }
        }
        for (Object proxyService : targets) {
            try {
                callMethod(proxyService, "notifySysUiStateFlagsForAllDisplays");
            } catch (Throwable ignored) {
            }
        }
    }

    private void hookWindowDecorationClass(String className) {
        Class<?> decorClass = findClassIfExists(className);
        if (decorClass == null) return;

        chainAllConstructors(decorClass, new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                Object result = chain.proceed();
                try {
                    registerWindowDecoration(chain.getThisObject());
                } catch (Throwable e) {
                    XposedLog.w(TAG, "registerWindowDecoration E: " + e);
                }
                return result;
            }
        });

        chainAllMethods(decorClass, "shouldHideCaption", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (isLocked(chain.getThisObject())) {
                    return true;
                }
                return chain.proceed();
            }
        });

        chainAllMethods(decorClass, "relayout", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (isLocked(chain.getThisObject())) {
                    try {
                        setObjectField(chain.getThisObject(), "mCaptionVisible", false);
                    } catch (Throwable ignored) {
                    }
                }
                return chain.proceed();
            }
        });

        chainAllMethods(decorClass, "updateVisibility", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (!chain.getArgs().isEmpty() && chain.getArgs().get(0) instanceof Boolean
                    && isLocked(chain.getThisObject())) {
                    Object[] args = chain.getArgs().toArray();
                    args[0] = false;
                    return chain.proceed(args);
                }
                return chain.proceed();
            }
        });

        chainAllMethods(decorClass, "pointInView", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (isLocked(chain.getThisObject())) {
                    return false;
                }
                return chain.proceed();
            }
        });
    }

    private void registerWindowDecoration(Object decor) {
        if (decor == null) return;
        for (WeakReference<Object> reference : mWindowDecorations) {
            if (reference.get() == decor) return;
        }
        mWindowDecorations.add(new WeakReference<>(decor));
    }

    private void hookDotViewClass(String className) {
        Class<?> dotViewClass = findClassIfExists(className);
        if (dotViewClass == null) return;

        chainAllMethods(dotViewClass, "setVisibility", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (chain.getThisObject() instanceof View view && isLocked(view)) {
                    Object[] args = chain.getArgs().toArray();
                    args[0] = View.GONE;
                    return chain.proceed(args);
                }
                return chain.proceed();
            }
        });

        chainAllMethods(dotViewClass, "onAttachedToWindow", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (chain.getThisObject() instanceof View view && isLocked(view)) {
                    view.setVisibility(View.GONE);
                }
                return chain.proceed();
            }
        });

        chainAllMethods(dotViewClass, "onDraw", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (chain.getThisObject() instanceof View view && isLocked(view)) {
                    return null;
                }
                return chain.proceed();
            }
        });
    }

    private void hookDecorationDotClass(String className) {
        Class<?> dotClass = findClassIfExists(className, getClassLoader());
        if (dotClass == null) return;

        chainAllConstructors(dotClass, new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                Object result = chain.proceed();
                try {
                    registerWindowDecoration(chain.getThisObject());
                } catch (Throwable e) {
                    XposedLog.w(TAG, "registerWindowDecoration(dot) E: " + e);
                }
                return result;
            }
        });

        chainAllMethods(dotClass, "shouldShowCaption", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (isLocked(chain.getThisObject())) {
                    return false;
                }
                return chain.proceed();
            }
        });

        chainAllMethods(dotClass, "updateVisibility", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (!chain.getArgs().isEmpty()
                    && chain.getArgs().get(0) instanceof SurfaceControl.Transaction tx
                    && isLocked(chain.getThisObject())) {
                    hideDecorationDotSurface(chain.getThisObject(), tx);
                    return null;
                }
                return chain.proceed();
            }
        });

        chainAllMethods(dotClass, "isTouchedInCaption", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (isLocked(chain.getThisObject())) {
                    return false;
                }
                return chain.proceed();
            }
        });

        chainAllMethods(dotClass, "createHandleMenu", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (isLocked(chain.getThisObject())) {
                    return null;
                }
                return chain.proceed();
            }
        });

        chainAllMethods(dotClass, "handleCaptionClicked", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (isLocked(chain.getThisObject())) {
                    return null;
                }
                return chain.proceed();
            }
        });

        hookDecorationBaseForDot(dotClass);
    }

    private void hookDecorationBaseForDot(Class<?> dotClass) {
        Class<?> baseClass = findClassIfExists(CLASS_MIUI_DECORATION_BASE, getClassLoader());
        if (baseClass == null) return;

        chainAllMethods(baseClass, "setVisibility", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (!chain.getArgs().isEmpty()
                    && chain.getArgs().get(0) instanceof Boolean
                    && dotClass.isInstance(chain.getThisObject())
                    && isLocked(chain.getThisObject())) {
                    Object[] args = chain.getArgs().toArray();
                    args[0] = false;
                    return chain.proceed(args);
                }
                return chain.proceed();
            }
        });

        chainAllMethods(baseClass, "relayout", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (dotClass.isInstance(chain.getThisObject()) && isLocked(chain.getThisObject())) {
                    try {
                        setObjectField(chain.getThisObject(), "mCaptionVisible", false);
                    } catch (Throwable ignored) {
                    }
                }
                return chain.proceed();
            }
        });

        chainAllMethods(baseClass, "pointInView", new XposedInterface.Hooker() {
            @Override
            public Object intercept(XposedInterface.Chain chain) throws Throwable {
                if (dotClass.isInstance(chain.getThisObject()) && isLocked(chain.getThisObject())) {
                    return false;
                }
                return chain.proceed();
            }
        });
    }

    private void hideDecorationDotSurface(Object decor, SurfaceControl.Transaction tx) {
        try {
            setObjectField(decor, "mCaptionVisible", false);
        } catch (Throwable ignored) {
        }
        try {
            Object surface = getObjectField(decor, "mCaptionContainerSurface");
            if (surface instanceof SurfaceControl sc && sc.isValid()) {
                tx.setVisibility(sc, false);
            }
        } catch (Throwable ignored) {
        }
    }

    private void updateWindowDecorVisibility(boolean isLocked) {
        Iterator<WeakReference<Object>> iterator = mWindowDecorations.iterator();
        while (iterator.hasNext()) {
            Object decor = iterator.next().get();
            if (decor == null) {
                iterator.remove();
                continue;
            }
            try {
                Method setCaptionVisibility = findMethodExactIfExists(
                    decor.getClass(), "setCaptionVisibility", new Class<?>[]{boolean.class});
                if (setCaptionVisibility != null) {
                    callMethod(decor, "setCaptionVisibility", !isLocked);
                    continue;
                }
                boolean visible = !isLocked;
                if (visible) {
                    Method shouldShowCaption = findMethodExactIfExists(
                        decor.getClass(), "shouldShowCaption", new Class<?>[0]);
                    if (shouldShowCaption != null) {
                        visible = Boolean.TRUE.equals(callMethod(decor, "shouldShowCaption"));
                    }
                }
                try {
                    Method setVisibilityTx = decor.getClass().getMethod(
                        "setVisibility", boolean.class, SurfaceControl.Transaction.class);
                    try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                        setVisibilityTx.invoke(decor, visible, tx);
                        tx.apply();
                    }
                    continue;
                } catch (NoSuchMethodException ignored) {
                }
                callMethod(decor, "setVisibility", visible);
            } catch (Throwable e) {
                XposedLog.w(TAG, "updateWindowDecorVisibility error: " + e);
            }
        }
    }

    private void updateStatusBarVisibility(Context context) {
        boolean isLocked = getLockApp(context) != -1;
        boolean wasLocked = Boolean.TRUE.equals(mLastLockedState);
        boolean stateChanged = mLastLockedState == null || mLastLockedState != isLocked;
        mLastLockedState = isLocked;
        if (stateChanged) {
            XposedLog.d(TAG, "lockState locked=" + isLocked);
        }

        if (mStatusBarView != null) {
            mStatusBarView.setVisibility(isLocked ? View.GONE : View.VISIBLE);
        }

        updateGestureHandleVisibility(isLocked);
        updateWindowDecorVisibility(isLocked);

        if (stateChanged && isPad()) {
            refreshLauncherProxySysUiFlags();
        }

        if (stateChanged && wasLocked && !isLocked) {
            refreshNavigationBarPinningState();
            refreshTaskbarPinningState();
            refreshNavigationTransientState();
            refreshTaskbarTransientState();
            refreshStatusBarDisableFlags(context);
        }
    }

    private void updateGestureHandleVisibility(boolean isLocked) {
        Iterator<WeakReference<View>> iterator = mGestureHandleViews.iterator();
        while (iterator.hasNext()) {
            View handleView = iterator.next().get();
            if (handleView == null) {
                iterator.remove();
                continue;
            }
            if (isLocked) {
                if (!mHandleVisibilityBackup.containsKey(handleView)) {
                    mHandleVisibilityBackup.put(handleView, handleView.getVisibility());
                }
                if (!mHandleAlphaBackup.containsKey(handleView)) {
                    mHandleAlphaBackup.put(handleView, handleView.getAlpha());
                }
                if (handleView.getVisibility() != View.GONE) {
                    handleView.setVisibility(View.GONE);
                }
                if (handleView.getAlpha() != 0f) {
                    handleView.setAlpha(0f);
                }
            } else {
                Float oldAlpha = mHandleAlphaBackup.remove(handleView);
                if (oldAlpha != null && handleView.getAlpha() != oldAlpha) {
                    handleView.setAlpha(oldAlpha);
                }
                Integer oldVisibility = mHandleVisibilityBackup.remove(handleView);
                if (oldVisibility != null && handleView.getVisibility() != oldVisibility) {
                    handleView.setVisibility(oldVisibility);
                }
            }
        }
    }

    private void refreshNavigationBarPinningState() {
        Iterator<WeakReference<Object>> iterator = mNavigationBars.iterator();
        while (iterator.hasNext()) {
            Object navigationBar = iterator.next().get();
            if (navigationBar == null) {
                iterator.remove();
                continue;
            }
            try {
                setObjectField(navigationBar, "mScreenPinningActive", false);
                clearScreenPinningSysUiFlag(navigationBar);
                Object navView = getObjectField(navigationBar, "mView");
                if (navView != null) {
                    callMethod(navView, "setInScreenPinning", false);
                }
                callMethod(navigationBar, "updateScreenPinningGestures");
                callMethod(navigationBar, "updateSystemUiStateFlags");
            } catch (Throwable ignored) {
            }
        }
    }

    private void clearScreenPinningSysUiFlag(Object navigationBar) {
        if (navigationBar == null) return;
        try {
            Object sysUiState = getObjectField(navigationBar, "mSysUiFlagsContainer");
            if (sysUiState == null) return;
            Object chain = callMethod(sysUiState, "setFlag", 1L, false);
            if (chain != null) {
                callMethod(chain, "commitUpdate");
            } else {
                callMethod(sysUiState, "commitUpdate");
            }
        } catch (Throwable ignored) {
        }
    }

    private void refreshTaskbarPinningState() {
        Iterator<WeakReference<Object>> iterator = mTaskbarDelegates.iterator();
        while (iterator.hasNext()) {
            Object taskbarDelegate = iterator.next().get();
            if (taskbarDelegate == null) {
                iterator.remove();
                continue;
            }
            try {
                Object sysUiState = getObjectField(taskbarDelegate, "mSysUiState");
                if (sysUiState == null) continue;
                Object chain = callMethod(sysUiState, "setFlag", 1L, false);
                if (chain != null) {
                    callMethod(chain, "commitUpdate");
                } else {
                    callMethod(sysUiState, "commitUpdate");
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void refreshNavigationTransientState() {
        Iterator<WeakReference<Object>> iterator = mNavigationBars.iterator();
        while (iterator.hasNext()) {
            Object navigationBar = iterator.next().get();
            if (navigationBar == null) {
                iterator.remove();
                continue;
            }
            try {
                setObjectField(navigationBar, "mTransientShown", false);
            } catch (Throwable ignored) {
            }
            try {
                setObjectField(navigationBar, "mTransientShownFromGestureOnSystemBar", false);
            } catch (Throwable ignored) {
            }
            try {
                Object edgeBack = getObjectField(navigationBar, "mEdgeBackGestureHandler");
                if (edgeBack != null) {
                    setObjectField(edgeBack, "mIsNavBarShownTransiently", false);
                }
            } catch (Throwable ignored) {
            }
            try {
                callMethod(navigationBar, "updateSystemUiStateFlags");
            } catch (Throwable ignored) {
            }
        }
    }

    private void refreshTaskbarTransientState() {
        Iterator<WeakReference<Object>> iterator = mTaskbarDelegates.iterator();
        while (iterator.hasNext()) {
            Object taskbarDelegate = iterator.next().get();
            if (taskbarDelegate == null) {
                iterator.remove();
                continue;
            }
            try {
                setObjectField(taskbarDelegate, "mTaskbarTransientShowing", false);
            } catch (Throwable ignored) {
            }
            try {
                Object edgeBack = getObjectField(taskbarDelegate, "mEdgeBackGestureHandler");
                if (edgeBack != null) {
                    setObjectField(edgeBack, "mIsNavBarShownTransiently", false);
                }
            } catch (Throwable ignored) {
            }
            try {
                callMethod(taskbarDelegate, "updateSysuiFlags");
            } catch (Throwable ignored) {
            }
        }
    }

    private void refreshStatusBarDisableFlags(Context context) {
        if (context == null) return;
        try {
            Class<?> dependencyClass = findClassIfExists("com.android.systemui.Dependency");
            Class<?> commandQueueClass = findClassIfExists("com.android.systemui.statusbar.CommandQueue");
            if (dependencyClass == null || commandQueueClass == null) return;

            Object commandQueue = null;
            try {
                Object dependency = getStaticObjectField(dependencyClass, "sDependency");
                if (dependency != null) {
                    commandQueue = callMethod(dependency, "getDependencyInner", commandQueueClass);
                }
            } catch (Throwable ignored) {
            }
            if (commandQueue == null) {
                try {
                    commandQueue = callStaticMethod(dependencyClass, "get", commandQueueClass);
                } catch (Throwable ignored) {
                }
            }
            if (commandQueue == null) return;

            int displayId = resolveDisplayId(context);
            callMethod(commandQueue, "recomputeDisableFlags", displayId, false);
        } catch (Throwable ignored) {
        }
    }

    private int resolveDisplayId(Context context) {
        if (context == null) return 0;
        try {
            Object display = callMethod(context, "getDisplay");
            if (display != null) {
                Object displayId = callMethod(display, "getDisplayId");
                if (displayId instanceof Integer) {
                    return (Integer) displayId;
                }
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private Context resolveContext(Object target) {
        if (target instanceof Context) return (Context) target;
        if (target instanceof View) return ((View) target).getContext();
        if (target == null) return null;
        try {
            Object context = getObjectField(target, "mContext");
            if (context instanceof Context) return (Context) context;
        } catch (Throwable ignored) {
        }
        try {
            Object context = getObjectField(target, "context");
            if (context instanceof Context) return (Context) context;
        } catch (Throwable ignored) {
        }
        try {
            Object outer = getObjectField(target, "this$0");
            if (outer != null && outer != target) {
                return resolveContext(outer);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private boolean isLocked(Object target) {
        Boolean cached = mLastLockedState;
        if (cached != null) {
            return cached;
        }
        try {
            Context context = resolveContext(target);
            if (context == null) return false;
            registerObserverIfNeeded(context);
            return Boolean.TRUE.equals(mLastLockedState);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static int getLockApp(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), SETTING_KEY_LOCK_APP, -1);
        } catch (Throwable e) {
            XposedLog.w("LockApp", "getInt hyceiler_lock_app e: " + e);
        }
        return -1;
    }

    private synchronized void registerObserverIfNeeded(Context context) {
        if (context == null || mObserverRegistered) return;
        reconcileStaleLockState(context);
        if (mLastLockedState == null) {
            mLastLockedState = getLockApp(context) != -1;
        }
        ContentObserver contentObserver = new ContentObserver(new Handler(context.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange) {
                updateStatusBarVisibility(context);
            }
        };
        context.getContentResolver().registerContentObserver(
            Settings.Global.getUriFor(SETTING_KEY_LOCK_APP),
            false,
            contentObserver
        );
        mObserverRegistered = true;
        registerContentObserverHotReloadCleanup(context.getContentResolver(), contentObserver);
        putHotReloadRuntimeState(STATE_CONTEXT, context);
    }
}
