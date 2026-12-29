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
package com.sevtinge.hyperceiler.libhook.rules.systemframework.freeform;

import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Handler;
import android.provider.Settings;
import android.util.Pair;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.api.ProjectApi;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** Remember only confirmed freeform transitions. The ROM retains the final launch decision. */
public class StickyFloatingWindows extends BaseHook {
    private static final String WM = "com.android.server.wm.";
    private static final String ATMS = "ActivityTaskManagerService";
    private static final String MANAGER = "MiuiFreeFormManagerService";
    private static final String MODIFY = "modifyLaunchActivityOptionIfNeed";
    private static final String HOT_RELOAD_CONTEXT_KEY = "StickyFloatingWindows.systemContext";
    private static final String HOT_RELOAD_ATMS_KEY = "StickyFloatingWindows.activityTaskManagerService";
    private static final String STORE = ProjectApi.mAppModulePkg + ".fw.apps";
    private static final Pattern PACKAGE = Pattern.compile("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+");
    private static final int MAX_RECORDS = 256;
    private static final int MAX_LENGTH = 32768;
    private static final int FREEFORM = 5;
    private final ConcurrentHashMap<String, Pair<Float, Rect>> windows = new ConcurrentHashMap<>();
    private final AtomicBoolean warned = new AtomicBoolean();
    private Class<?> utils;
    private Class<?> adapter;
    private volatile Handler handler;
    private volatile Context systemContext;

    @Override
    public void init() {
        utils = findClassIfExists("android.util.MiuiMultiWindowUtils");
        adapter = findClassIfExists("android.util.MiuiMultiWindowAdapter");
        if (utils == null || adapter == null) return;
        installLaunch("MiuiFreeformServiceImpl", false);
        installLaunch("ActivityStarterInjector", true);
        install(ATMS, "onSystemReady", void.class, false, p ->
            initialize(p.getThisObject(), contextOf(p.getThisObject())));
        install("ActivityTaskSupervisor", "startActivityFromRecents", int.class, true,
            this::recents, int.class, int.class, int.class, "SafeActivityOptions");

        // OS4 dispatches 0/1 after adding normal/mini windows, including delayed
        // registration once getStackPackageName() becomes available.
        install(MANAGER, "dispatchFreeFormStackModeChanged", void.class, false, p -> {
            int action = (int) p.getArgs()[0];
            if (action == 0 || action == 1) remember(p.getArgs()[1], null);
        }, int.class, "MiuiFreeFormActivityStack");
        install(MANAGER, "onActivityStackConfigurationChanged", void.class, false, p -> {
            Object task = p.getArgs()[0];
            if (task == null) return;
            int mode = (int) callMethod(task, "getWindowingMode");
            if (mode == FREEFORM) {
                Object stack = callMethod(p.getThisObject(), "getMiuiFreeFormActivityStack",
                    getIntField(task, "mTaskId"));
                if (stack != null && callMethod(task, "getBounds") instanceof Rect bounds) {
                    remember(stack, bounds);
                }
            } else if (mode == 1 && Integer.valueOf(FREEFORM).equals(p.getArgs()[1])) {
                forget(packageOf(getObjectField(task, "intent")));
            }
        }, "Task", int.class, int.class);
        install("MiuiFreeFormGestureController", "moveFreeformToFullScreen", void.class, false, p -> {
            Object stack = p.getArgs()[0];
            if (stack == null) return;
            Object task = getObjectField(stack, "mTask");
            if (task != null && Integer.valueOf(1).equals(callMethod(task, "getWindowingMode"))) {
                forget(stackPackage(stack));
            }
        }, "MiuiFreeFormActivityStack");

        Callback mini = p -> remember(taskStack(p.getThisObject(), (int) p.getArgs()[0]), null);
        install(ATMS, "launchMiniFreeFormWindowVersion2", void.class, false, mini,
            int.class, int.class, String.class, Rect.class);
        install(ATMS, "launchMiniFreeFormWindowTest", void.class, false, mini, int.class);
        install(ATMS, "launchSmallFreeFormWindow", void.class, false, p -> {
            Object info = p.getArgs()[0];
            if (info != null) remember(taskStack(p.getThisObject(), getIntField(info, "taskId")), null);
        }, android.app.ActivityManager.RunningTaskInfo.class);
        install(ATMS, "resizeTask", void.class, false, p -> {
            if (p.getArgs()[1] instanceof Rect bounds) {
                remember(taskStack(p.getThisObject(), (int) p.getArgs()[0]), bounds);
            }
        }, int.class, Rect.class, int.class);

        initialize(getHotReloadRuntimeState(HOT_RELOAD_ATMS_KEY, Object.class),
            getHotReloadRuntimeState(HOT_RELOAD_CONTEXT_KEY, Context.class));
    }

    @FunctionalInterface
    private interface Callback { void apply(HookParam param) throws ReflectiveOperationException; }

    private void warnOnce(Throwable error) {
        if (warned.compareAndSet(false, true)) {
            XposedLog.w(TAG, "Skipping incompatible freeform operation", error);
        }
    }

    // Bind exact declared signatures. Missing optional methods never abort the other routes.
    private void install(String owner, String name, Class<?> result, boolean before,
                         Callback callback, Object... types) {
        try {
            Class<?> target = findClassIfExists(WM + owner);
            if (target == null) return;
            Class<?>[] parameters = new Class<?>[types.length];
            for (int i = 0; i < types.length; i++) {
                parameters[i] = types[i] instanceof Class<?> c ? c : findClassIfExists(WM + types[i]);
                if (parameters[i] == null) return;
            }
            Method method = target.getDeclaredMethod(name, parameters);
            if (method.getReturnType() == result) bind(method, before, callback);
        } catch (NoSuchMethodException ignored) {
            // Optional ROM variant.
        } catch (Throwable error) {
            warnOnce(error);
        }
    }

    private void bind(Method method, boolean before, Callback callback) {
        hookMethod(method, new IMethodHook() {
            private void run(HookParam p) {
                try {
                    if (!p.isSkipped() && !p.getHasThrowable()) callback.apply(p);
                } catch (Throwable error) {
                    warnOnce(error);
                }
            }

            @Override public void before(HookParam p) { if (before) run(p); }
            @Override public void after(HookParam p) { if (!before) run(p); }
        });
    }

    private void installLaunch(String owner, boolean legacy) {
        try {
            Class<?> target = findClassIfExists(WM + owner);
            if (target == null) return;
            for (Method method : target.getDeclaredMethods()) {
                if (!MODIFY.equals(method.getName()) || method.getReturnType() != ActivityOptions.class) continue;
                Class<?>[] types = method.getParameterTypes();
                int index = launchOptionsIndex(types, legacy);
                if (index >= 0) bind(method, true, p -> launch(p.getArgs(), index, legacy));
            }
        } catch (Throwable error) {
            warnOnce(error);
        }
    }

    static int launchOptionsIndex(Class<?>[] types, boolean legacy) {
        if (!legacy) {
            return types.length == 3 && types[0].getName().equals(WM + "RootWindowContainer")
                && types[1] == ActivityOptions.class && types[2] == Intent.class ? 1 : -1;
        }
        if (types.length != 8 || types[5] != Intent.class || !types[7].getName().equals(WM + "ActivityRecord")) return -1;
        int found = -1;
        for (int i = 1; i < types.length; i++) {
            if (types[i] != ActivityOptions.class) continue;
            if (found != -1) return -1;
            found = i;
        }
        return found;
    }

    private void launch(Object[] args, int index, boolean legacy) {
        if (args[0] == null || windows.isEmpty()) return;
        Object destination = args[legacy ? 5 : 2];
        String pkg = packageOf(destination);
        if (pkg == null || !windows.containsKey(pkg)) return;
        Object source = legacy ? args[7] : callMethod(args[0], "getTopResumedActivity");
        if (source == null) return;
        String from = packageOf(getObjectField(source, "intent"));
        if (from == null || from.equals(pkg)) return;
        Context context = contextOf(args[0]);
        if (context == null) return;
        // A before hook lets MIUI reset mode 5 to 0 on lock-mode screens.
        ActivityOptions candidate = candidate(context, (ActivityOptions) args[index], (Intent) destination);
        if (candidate != null) args[index] = candidate;
    }

    private void recents(HookParam p) throws ReflectiveOperationException {
        Object safe = p.getArgs()[3];
        if (safe == null || windows.isEmpty()) return;
        Object supervisor = p.getThisObject();
        Object service = getObjectField(supervisor, "mService");
        if (service == null) return;
        Context context = contextOf(service);
        Object root = getObjectField(supervisor, "mRootWindowContainer");
        Object lock = getObjectField(service, "mGlobalLock");
        if (root == null || context == null || lock == null) return;
        Intent intent;
        synchronized (lock) {
            // MATCH_ATTACHED_TASK_ONLY. Do not restore or move tasks during a lookup.
            Object task = callMethod(root, "anyTaskForId", p.getArgs()[2], 0);
            if (task == null || !(getObjectField(task, "intent") instanceof Intent base)) return;
            intent = base;
        }
        String pkg = packageOf(intent);
        if (pkg == null || !windows.containsKey(pkg)) return;
        // Avoid modifying final mOriginalOptions or merging two callers' options.
        if (getObjectField(safe, "mCallerOptions") != null) return;
        ActivityOptions original = (ActivityOptions) getObjectField(safe, "mOriginalOptions");
        ActivityOptions candidate = candidate(context, original, intent);
        if (candidate == null) return;
        // OS4's constructor takes the original PID, UID in that order. The ROM
        // still runs SafeActivityOptions.getOptions and checkPermissions itself.
        p.getArgs()[3] = safe.getClass().getConstructor(ActivityOptions.class, int.class, int.class)
            .newInstance(candidate, getIntField(safe, "mOriginalCallingPid"), getIntField(safe, "mOriginalCallingUid"));
        if (android.os.Build.VERSION.SDK_INT < 36) {
            context.sendBroadcast(new Intent(ACTION_PREFIX + "dismissRecentsWhenFreeWindowOpen")
                .setPackage("com.miui.home").putExtra("package", pkg));
        }
    }

    private static Context contextOf(Object owner) {
        if (owner == null) return null;
        if (owner.getClass().getName().equals(WM + "RootWindowContainer")
            || owner.getClass().getName().equals(WM + "ActivityTaskSupervisor")) {
            owner = getObjectField(owner, "mService");
        }
        return owner != null && getObjectField(owner, "mContext") instanceof Context context ? context : null;
    }

    private static String packageOf(Object object) {
        if (!(object instanceof Intent intent)) return null;
        ComponentName component = intent.getComponent();
        return component == null ? null : component.getPackageName();
    }

    private static String stackPackage(Object stack) {
        return stack != null && callMethod(stack, "getStackPackageName") instanceof String pkg ? pkg : null;
    }

    private static Object taskStack(Object service, int id) {
        Object manager = getObjectField(service, "mMiuiFreeFormManagerService");
        return manager == null ? null : callMethod(manager, "getMiuiFreeFormActivityStack", id);
    }

    private static boolean allowedPackage(String pkg) {
        return pkg != null && pkg.length() <= 255 && !pkg.equals("com.miui.home")
            && !pkg.equals("com.miui.securitycenter") && PACKAGE.matcher(pkg).matches();
    }

    private boolean allowedByRom(String pkg) {
        if (!allowedPackage(pkg)) return false;
        Object restricted = callStaticMethod(adapter, "getFreeformBlackList");
        return restricted instanceof List<?> list && !list.contains(pkg);
    }

    private ActivityOptions candidate(Context context, ActivityOptions original, Intent intent) {
        String pkg = packageOf(intent);
        if (pkg == null) return null;
        Pair<Float, Rect> saved = windows.get(pkg);
        if (saved == null || !allowedByRom(pkg)) return null;
        Object blocked = getStaticObjectField(adapter, "START_FROM_FREEFORM_BLACK_LIST_ACTIVITY");
        if (!(blocked instanceof List<?> activities)
            || activities.contains(intent.getComponent().flattenToShortString())) return null;
        if (original != null && (!Integer.valueOf(0).equals(callMethod(original, "getLaunchWindowingMode"))
            || original.getLaunchDisplayId() > 0 || original.getLaunchBounds() != null)) return null;
        Rect bounds = saved.second;
        if (bounds == null) bounds = (Rect) callStaticMethod(utils, "getFreeformRect", context);
        if (!validRect(bounds)) return null;
        // Build off to the side. A missing injector or failed setter must not partially mutate the caller.
        ActivityOptions next = original == null ? ActivityOptions.makeBasic()
            : (ActivityOptions) callStaticMethod(ActivityOptions.class, "fromBundle", original.toBundle());
        if (next == null || next == original) return null;
        int flags = (int) callMethod(next, "getMiuiConfigFlag");
        callMethod(next, "setLaunchWindowingMode", FREEFORM);
        callMethod(next, "setMiuiConfigFlag", flags | 2);
        next.setLaunchBounds(new Rect(bounds));
        Object injector = callMethod(next, "getActivityOptionsInjector");
        if (injector == null) return null;
        callMethod(injector, "setFreeformScale", saved.first == 0f ? 0.7f : saved.first);
        return next;
    }

    private void remember(Object stack, Rect bounds) {
        if (handler == null) return;
        String pkg = stackPackage(stack);
        if (!allowedByRom(pkg)) return;
        Pair<Float, Rect> previous = windows.get(pkg);
        if (previous == null && windows.size() >= MAX_RECORDS) return;
        if (bounds == null) {
            if (windows.putIfAbsent(pkg, new Pair<>(0f, null)) == null) scheduleSave();
            return;
        }
        float scale = (float) callMethod(stack, "getFreeFormScale");
        if (!validScale(scale) || !validRect(bounds)) return;
        if (previous != null && previous.first == scale && bounds.equals(previous.second)) return;
        windows.put(pkg, new Pair<>(scale, new Rect(bounds)));
        scheduleSave();
    }

    private void forget(String pkg) {
        if (pkg != null && windows.remove(pkg) != null) scheduleSave();
    }

    private static boolean validScale(float scale) {
        return Float.isFinite(scale) && scale > 0 && scale <= 2;
    }

    private static boolean validRect(Rect rect) {
        // Check endpoints before subtracting them, including partially off-screen windows.
        return rect != null && rect.left >= -32768 && rect.top >= -32768
            && rect.right <= 32768 && rect.bottom <= 32768 && rect.right > 0 && rect.bottom > 0
            && !rect.isEmpty();
    }

    String serializeFwApps() {
        StringBuilder data = new StringBuilder();
        for (Map.Entry<String, Pair<Float, Rect>> entry : windows.entrySet()) {
            Pair<Float, Rect> value = entry.getValue();
            String record = entry.getKey() + ":" + value.first + ":"
                + (value.second == null ? "-" : value.second.flattenToString());
            if (data.length() + record.length() + 1 > MAX_LENGTH) break;
            if (data.length() != 0) data.append('|');
            data.append(record);
        }
        return data.toString();
    }

    void unserializeFwApps(String data) {
        windows.clear();
        if (data == null || data.isEmpty() || data.length() > MAX_LENGTH) return;
        for (String record : data.split("\\|")) {
            if (windows.size() >= MAX_RECORDS) break;
            if (record.length() > 350) continue;
            String[] fields = record.split(":", 3);
            if (fields.length != 3 || !allowedPackage(fields[0])) continue;
            try {
                float scale = Float.parseFloat(fields[1]);
                Rect bounds = "-".equals(fields[2]) ? null : Rect.unflattenFromString(fields[2]);
                if (bounds == null ? scale != 0f || !"-".equals(fields[2]) : !validScale(scale) || !validRect(bounds)) continue;
                windows.put(fields[0], new Pair<>(scale, bounds));
            } catch (RuntimeException malformed) {
                // Bad coordinates or scale in one record must not poison the next one.
            }
        }
    }

    private final Runnable save = () -> {
        try {
            Context context = systemContext;
            if (context != null) Settings.Global.putString(context.getContentResolver(), STORE, serializeFwApps());
        } catch (Throwable error) {
            warnOnce(error);
        }
    };

    private void scheduleSave() {
        Handler current = handler;
        if (current == null) return;
        // Coalesce resize bursts. Never write settings while holding a WM lock.
        current.removeCallbacks(save);
        current.postDelayed(save, 250L);
    }

    private synchronized void initialize(Object atms, Context context) {
        if (atms == null || context == null || handler != null) return;
        try {
            unserializeFwApps(Settings.Global.getString(context.getContentResolver(), STORE));
            Handler saver = new Handler(context.getMainLooper());
            registerHotReloadCleanup(() -> {
                handler = null;
                systemContext = null;
                saver.removeCallbacks(save);
                windows.clear();
            });
            systemContext = context;
            handler = saver;
            putHotReloadRuntimeState(HOT_RELOAD_CONTEXT_KEY, context);
            putHotReloadRuntimeState(HOT_RELOAD_ATMS_KEY, atms);
        } catch (Throwable error) {
            warnOnce(error);
        }
    }
}
