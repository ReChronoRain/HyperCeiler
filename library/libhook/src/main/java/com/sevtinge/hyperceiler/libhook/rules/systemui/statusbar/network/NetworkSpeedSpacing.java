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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.network;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.SystemClock;
import android.util.Log;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.StatusBarRefreshClock;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

public class NetworkSpeedSpacing extends BaseHook {

    private static final int MSG_UPDATE_NETWORK_SPEED = 200001;
    private static final int MSG_UPDATE_TEXT = 100004;
    private static final int DEFAULT_INTERVAL = 40;
    private static final int MIN_INTERVAL = 10;
    private static final int MAX_INTERVAL = 100;
    private static final long ORIGINAL_INTERVAL = 4000L;
    private static final String KEY_UPDATE_SPACING = "system_ui_statusbar_network_speed_update_spacings";

    // Values must not retain their weak keys through a Handler's this$0 field.
    private final WeakHashMap<Object, RefreshState> refreshStates = new WeakHashMap<>();
    private final WeakHashMap<Object, WeakReference<Object>> postUpdateControllers = new WeakHashMap<>();
    private final ThreadLocal<Dispatch> dispatch = new ThreadLocal<>();
    private final ThreadLocal<Boolean> flushingHeldUiMessage = new ThreadLocal<>();
    private volatile Boolean hasStatusBarHiddenField;
    private volatile boolean screenListenerRegistered;
    private volatile boolean bypassNextHold;
    private volatile long cachedIntervalMs = -1L;
    private boolean warned;

    private volatile Field handlerThis0Field;
    private volatile Field controllerBgHandlerField;
    private volatile Field controllerUiHandlerField;
    private volatile Field controllerContextField;
    private volatile Field controllerSpeedStateField;
    private volatile Field speedStateVisibleField;
    private volatile Field controllerHiddenField;

    private final SharedPreferences.OnSharedPreferenceChangeListener prefChangeListener =
        (prefs, key) -> {
            if (key != null && (key.equals(KEY_UPDATE_SPACING) || key.endsWith(KEY_UPDATE_SPACING))) {
                cachedIntervalMs = readCustomInterval();
            }
        };

    private final StatusBarRefreshClock.FrameTickListener frameTickListener =
        new StatusBarRefreshClock.FrameTickListener() {
            @Override
            public long getIntervalMs() {
                synchronized (refreshStates) {
                    if (refreshStates.isEmpty()) return 0L;
                }
                return getCustomInterval();
            }

            @Override
            public void onFrameTick(long nowMs, long alignedBoundaryMs) {
                flushHeldUiMessages();
            }
        };

    private final StatusBarRefreshClock.ScreenStateListener screenStateListener =
        new StatusBarRefreshClock.ScreenStateListener() {
            @Override
            public void onScreenOn() {
                handleScreenOn();
            }

            @Override
            public void onScreenOff() {
                handleScreenOff();
            }
        };

    @Override
    public void init() {
        cachedIntervalMs = readCustomInterval();
        try {
            SharedPreferences sp = PrefsBridge.getSharedPreferences();
            if (sp != null) {
                sp.registerOnSharedPreferenceChangeListener(prefChangeListener);
            }
        } catch (Throwable ignored) {
        }

        registerHotReloadCleanup(() -> {
            StatusBarRefreshClock.unregisterScreenListener(screenStateListener);
            StatusBarRefreshClock.unregisterFrameTickListener(frameTickListener);
            try {
                SharedPreferences sp = PrefsBridge.getSharedPreferences();
                if (sp != null) {
                    sp.unregisterOnSharedPreferenceChangeListener(prefChangeListener);
                }
            } catch (Throwable ignored) {
            }
            screenListenerRegistered = false;
            bypassNextHold = false;
            cachedIntervalMs = -1L;
            handlerThis0Field = null;
            controllerBgHandlerField = null;
            controllerUiHandlerField = null;
            controllerContextField = null;
            controllerSpeedStateField = null;
            speedStateVisibleField = null;
            controllerHiddenField = null;
            List<RefreshState> states;
            synchronized (refreshStates) {
                states = new ArrayList<>(refreshStates.values());
                refreshStates.clear();
            }
            for (RefreshState state : states) {
                clearHeldUiMessage(state);
            }
            synchronized (postUpdateControllers) {
                postUpdateControllers.clear();
            }
        });

        if (tryHookPostUpdateMethod()) return;

        try {
            Class<?> nscClass = findClassIfExists("com.android.systemui.statusbar.policy.NetworkSpeedController");
            if (nscClass != null) {
                for (String fieldName : new String[]{"mBgHandler", "mHandler"}) {
                    Field field = findFieldIfExists(nscClass, fieldName);
                    if (field != null) {
                        Class<?> fieldType = field.getType();
                        if (fieldType != Handler.class && tryHookHandlerClass(fieldType)) {
                            return;
                        }
                    }
                }
                for (Class<?> innerClass : nscClass.getDeclaredClasses()) {
                    if (tryHookHandlerClass(innerClass)) {
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        if (tryHookHandlerClass("com.android.systemui.statusbar.policy.NetworkSpeedController$5")) return;
        if (tryHookHandlerClass("com.android.systemui.statusbar.policy.NetworkSpeedController$4")) return;
        tryHookHandlerClass("com.android.systemui.statusbar.policy.NetworkSpeedController$2");
    }

    private boolean tryHookPostUpdateMethod() {
        try {
            Class<?> nscClass = findClassIfExists("com.android.systemui.statusbar.policy.NetworkSpeedController");
            if (nscClass == null) return false;
            nscClass.getDeclaredMethod("postUpdateNetworkSpeedDelay", long.class);
            return findAndHookMethod(nscClass, "postUpdateNetworkSpeedDelay", long.class, new PostUpdateHook()) != null;
        } catch (Throwable e) {
            return false;
        }
    }

    private boolean tryHookHandlerClass(String className) {
        return tryHookHandlerClass(findClassIfExists(className));
    }

    private boolean tryHookHandlerClass(Class<?> cls) {
        if (cls == null || !Handler.class.isAssignableFrom(cls)) return false;
        try {
            cls.getDeclaredMethod("handleMessage", Message.class);
            return findAndHookMethod(cls, "handleMessage", Message.class, new HandleMessageHook()) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    private void ensureScreenListener(Object controller) {
        if (screenListenerRegistered || controller == null) return;
        Context ctx = getControllerContext(controller);
        if (ctx == null) return;
        synchronized (this) {
            if (screenListenerRegistered) return;
            screenListenerRegistered = true;
            StatusBarRefreshClock.registerScreenListener(ctx, screenStateListener);
            StatusBarRefreshClock.registerFrameTickListener(ctx, frameTickListener);
        }
    }

    private Object readControllerFromHandler(Object handler) throws Throwable {
        Field f = handlerThis0Field;
        if (f == null) {
            f = findFieldIfExists(handler.getClass(), "this$0");
            if (f != null) {
                f.setAccessible(true);
                handlerThis0Field = f;
            }
        }
        return f != null ? f.get(handler) : getObjectField(handler, "this$0");
    }

    private Object readControllerField(Object controller, String name, int slot) throws Throwable {
        Field f = switch (slot) {
            case 0 -> controllerBgHandlerField;
            case 1 -> controllerUiHandlerField;
            case 2 -> controllerContextField;
            case 3 -> controllerSpeedStateField;
            default -> null;
        };
        if (f == null) {
            f = findFieldIfExists(controller.getClass(), name);
            if (f != null) {
                f.setAccessible(true);
                switch (slot) {
                    case 0 -> controllerBgHandlerField = f;
                    case 1 -> controllerUiHandlerField = f;
                    case 2 -> controllerContextField = f;
                    case 3 -> controllerSpeedStateField = f;
                    default -> {
                    }
                }
            }
        }
        return f != null ? f.get(controller) : getObjectField(controller, name);
    }

    private Context getControllerContext(Object controller) {
        if (controller == null) return null;
        try {
            Object ctx = readControllerField(controller, "mContext", 2);
            return (ctx instanceof Context c) ? c : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private boolean isControllerVisible(Object controller) {
        try {
            Object speedState = readControllerField(controller, "mNetworkSpeedState", 3);
            if (speedState != null) {
                Field vf = speedStateVisibleField;
                if (vf == null) {
                    vf = findFieldIfExists(speedState.getClass(), "visible");
                    if (vf != null) {
                        vf.setAccessible(true);
                        speedStateVisibleField = vf;
                    }
                }
                boolean visible = vf != null ? vf.getBoolean(speedState) : getBooleanField(speedState, "visible");
                if (!visible) return false;
            }

            Boolean hasHidden = hasStatusBarHiddenField;
            if (hasHidden == null) {
                Field hf = findFieldIfExists(controller.getClass(), "mIsStatusBarHidden");
                if (hf != null) {
                    hf.setAccessible(true);
                    controllerHiddenField = hf;
                }
                hasHidden = hf != null;
                hasStatusBarHiddenField = hasHidden;
            }
            if (hasHidden) {
                Field hf = controllerHiddenField;
                if (hf != null ? hf.getBoolean(controller) : getBooleanField(controller, "mIsStatusBarHidden")) {
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            warnOnce(t);
            return true;
        }
    }

    private void handleScreenOff() {
        List<RefreshState> states;
        synchronized (refreshStates) {
            states = new ArrayList<>(refreshStates.values());
        }
        for (RefreshState state : states) {
            clearHeldUiMessage(state);
            Handler bg = state.bg.get();
            if (bg != null) {
                bg.removeMessages(MSG_UPDATE_NETWORK_SPEED);
            }
        }

        List<Object> controllers = snapshotPostUpdateControllers();
        for (Object controller : controllers) {
            try {
                Object background = readControllerField(controller, "mBgHandler", 0);
                if (background instanceof Handler bg) {
                    bg.removeMessages(MSG_UPDATE_NETWORK_SPEED);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private void handleScreenOn() {
        bypassNextHold = true;
        List<RefreshState> states;
        synchronized (refreshStates) {
            states = new ArrayList<>(refreshStates.values());
        }
        for (RefreshState state : states) {
            Handler ui = state.ui.get();
            if (ui != null) {
                ui.post(() -> resumeOnControlHandler(state));
            }
        }

        List<Object> controllers = snapshotPostUpdateControllers();
        for (Object controller : controllers) {
            try {
                Object control = readControllerField(controller, "mHandler", 1);
                if (control instanceof Handler ui) {
                    ui.post(() -> {
                        if (!StatusBarRefreshClock.isScreenInteractive(getControllerContext(controller))) return;
                        if (!isControllerVisible(controller)) return;
                        try {
                            callMethod(controller, "postUpdateNetworkSpeedDelay", 0L);
                        } catch (Throwable ignored) {
                        }
                    });
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private List<Object> snapshotPostUpdateControllers() {
        List<Object> list = new ArrayList<>();
        synchronized (postUpdateControllers) {
            for (WeakReference<Object> ref : postUpdateControllers.values()) {
                Object c = ref.get();
                if (c != null) list.add(c);
            }
        }
        return list;
    }

    private void resumeOnControlHandler(RefreshState state) {
        try {
            Object controller = state.controller.get();
            Handler bg = state.bg.get();
            if (controller == null || bg == null) return;
            if (!StatusBarRefreshClock.isScreenInteractive(getControllerContext(controller))) return;
            if (!isControllerVisible(controller)) return;
            bg.removeMessages(MSG_UPDATE_NETWORK_SPEED);
            bg.sendEmptyMessage(MSG_UPDATE_NETWORK_SPEED);
        } catch (Throwable t) {
            warnOnce(t);
        }
    }

    private class PostUpdateHook implements IMethodHook {
        @Override
        public void before(HookParam param) {
            Object controller = param.getThisObject();
            if (controller != null) {
                synchronized (postUpdateControllers) {
                    if (!postUpdateControllers.containsKey(controller)) {
                        postUpdateControllers.put(controller, new WeakReference<>(controller));
                    }
                }
                ensureScreenListener(controller);
            }

            long interval = (long) param.getArgs()[0];
            if (interval == ORIGINAL_INTERVAL) {
                if (!StatusBarRefreshClock.isScreenInteractive(getControllerContext(controller))) {
                    try {
                        Object background = readControllerField(controller, "mBgHandler", 0);
                        if (background instanceof Handler bg) {
                            bg.removeMessages(MSG_UPDATE_NETWORK_SPEED);
                        }
                    } catch (Throwable ignored) {
                    }
                    param.setResult(null);
                    return;
                }
                param.getArgs()[0] = StatusBarRefreshClock.nextAlignedDelayMs(getCustomInterval());
            }
        }
    }

    private class HandleMessageHook implements IMethodHook {
        @Override
        public void before(HookParam param) {
            try {
                if (!(param.getArgs()[0] instanceof Message message)) return;
                Object target = param.getThisObject();
                Object controller = readControllerFromHandler(target);
                if (controller == null) return;
                Object background = readControllerField(controller, "mBgHandler", 0);
                Object control = readControllerField(controller, "mHandler", 1);
                if (!(background instanceof Handler bg) || !(control instanceof Handler ui)
                    || bg == ui || bg.getClass() != ui.getClass()) return;
                // This fallback observes both dispatchers through the same merged
                // class. Different classes need a separate, verified hook plan.
                boolean uiUpdate = target == ui && message.what == MSG_UPDATE_TEXT;
                if (uiUpdate) {
                    if (Boolean.TRUE.equals(flushingHeldUiMessage.get())) return;
                    ensureScreenListener(controller);
                    if (!StatusBarRefreshClock.isScreenInteractive(getControllerContext(controller))) {
                        param.setResult(null);
                        return;
                    }
                    long interval = getCustomInterval();
                    long msUntil = StatusBarRefreshClock.msUntilNextBoundary(interval);
                    if (!bypassNextHold && msUntil > 5L && msUntil <= 150L) {
                        RefreshState state = getOrCreateState(controller, bg, ui);
                        Message copy = Message.obtain(message);
                        Message oldHeld;
                        synchronized (state) {
                            oldHeld = state.heldUiMessage;
                            state.heldUiMessage = copy;
                        }
                        if (oldHeld != null) {
                            oldHeld.recycle();
                        }
                        param.setResult(null);
                        return;
                    }
                    bypassNextHold = false;
                    return;
                }

                boolean periodic = target == bg && message.what == MSG_UPDATE_NETWORK_SPEED;
                boolean visibility = target == ui && isVisibilityMessage(message.what);
                if (!periodic && !visibility) return;

                ensureScreenListener(controller);
                Context ctx = getControllerContext(controller);
                if (periodic && !StatusBarRefreshClock.isScreenInteractive(ctx)) {
                    bg.removeMessages(MSG_UPDATE_NETWORK_SPEED);
                    param.setResult(null);
                    return;
                }

                if (periodic && ctx != null) {
                    // 在 mBgHandler 后台线程完成自定义网速的 TrafficStats 采样与文本格式化，
                    // 主线程 Choreographer.doFrame 仅直接读取内存快照，零 Binder IPC。
                    try {
                        NewNetworkSpeed.preSampleOnBackground(ctx);
                    } catch (Throwable ignored) {
                    }
                }

                beginDispatch(param.getArgs(), controller, bg, ui, periodic, visibility);
            } catch (Throwable t) {
                warnOnce(t);
            }
        }

        @Override
        public void after(HookParam param) {
            Dispatch current = dispatch.get();
            // EzHook creates separate HookParam wrappers around the same argument
            // array. A skipped before callback must not consume a nested caller.
            if (current == null || current.args != param.getArgs()) return;
            if (current.previous == null) dispatch.remove();
            else dispatch.set(current.previous);
            RefreshState state = current.state;
            synchronized (state) {
                if (!current.periodic) {
                    // Also invalidate BG work begun while this UI control ran.
                    state.visibilityGeneration++;
                    return;
                }
                state.running--;
                if (param.getHasThrowable() || param.isSkipped()) return;
                state.completedCycle = current.cycle;
                state.completedGeneration = current.generation;
                state.completedAt = SystemClock.uptimeMillis();
                if (state.posted) return;
                state.posted = true;
            }
            try {
                Handler ui = state.ui.get();
                if (ui != null && ui.post(() -> retimeOnControlHandler(state))) return;
            } catch (Throwable t) {
                warnOnce(t);
            }
            // A quitting/failed UI queue leaves the original system timer alone;
            // a later successful BG cycle may retry posting.
            synchronized (state) {
                state.posted = false;
            }
        }
    }

    private RefreshState getOrCreateState(Object controller, Handler bg, Handler ui) {
        synchronized (refreshStates) {
            RefreshState state = refreshStates.get(controller);
            if (state == null) {
                state = new RefreshState(controller, bg, ui);
                refreshStates.put(controller, state);
            }
            return state;
        }
    }

    private void flushHeldUiMessages() {
        List<RefreshState> states;
        synchronized (refreshStates) {
            if (refreshStates.isEmpty()) return;
            states = new ArrayList<>(refreshStates.values());
        }
        for (RefreshState state : states) {
            Message held;
            synchronized (state) {
                held = state.heldUiMessage;
                state.heldUiMessage = null;
            }
            if (held == null) continue;
            Handler ui = state.ui.get();
            if (ui != null && Looper.myLooper() == ui.getLooper()) {
                flushingHeldUiMessage.set(Boolean.TRUE);
                try {
                    ui.handleMessage(held);
                } catch (Throwable t) {
                    warnOnce(t);
                } finally {
                    flushingHeldUiMessage.remove();
                    held.recycle();
                }
            } else {
                held.recycle();
            }
        }
    }

    private static void clearHeldUiMessage(RefreshState state) {
        Message oldHeld;
        synchronized (state) {
            oldHeld = state.heldUiMessage;
            state.heldUiMessage = null;
        }
        if (oldHeld != null) {
            oldHeld.recycle();
        }
    }

    private void beginDispatch(Object[] args, Object controller, Handler bg, Handler ui,
                               boolean periodic, boolean visibility) {
        RefreshState state = getOrCreateState(controller, bg, ui);
        synchronized (state) {
            if (visibility) state.visibilityGeneration++;
            Dispatch current = new Dispatch(args, state, periodic,
                state.visibilityGeneration, periodic ? ++state.startedCycle : 0, dispatch.get());
            dispatch.set(current);
            if (periodic) state.running++;
        }
    }

    private static boolean isVisibilityMessage(int what) {
        return what == 100001 || what == 100002 || what == 100003 || what == 100005;
    }

    private void retimeOnControlHandler(RefreshState state) {
        synchronized (state) {
            state.posted = false;
        }
        try {
            Handler ui = state.ui.get();
            Handler bg = state.bg.get();
            Object controller = state.controller.get();
            if (ui == null || bg == null || controller == null
                || Looper.myLooper() != ui.getLooper()) return;
            boolean active = isControllerVisible(controller)
                && StatusBarRefreshClock.isScreenInteractive(getControllerContext(controller));
            // Reflection and preference IPC stay outside the module state lock.
            // Visibility only changes on this UI Looper in the target ROM.
            long interval = active ? getCustomInterval() : 0L;
            retimeCompletedCycle(state, bg, active, interval);
        } catch (Throwable t) {
            warnOnce(t);
        }
    }

    private static void retimeCompletedCycle(RefreshState state, Handler bg, boolean active, long interval) {
        synchronized (state) {
            // Module state only: never acquire Handler/MessageQueue monitors.
            // Recheck after the unlocked reads: a running original BG callback
            // will publish its own completion. Holding this short lock through
            // queue submission prevents another BG before from entering then.
            if (state.running != 0 || state.completedCycle != state.startedCycle
                || state.handledCycle == state.completedCycle) return;
            state.handledCycle = state.completedCycle;
            if (!active) {
                // The ROM BG callback checks hidden but not visible, so it can
                // itself enqueue after a UI cancellation. Clean up on the UI
                // queue, where every ROM visibility cancellation is serialized.
                bg.removeMessages(MSG_UPDATE_NETWORK_SPEED);
                return;
            }
            if (state.completedGeneration != state.visibilityGeneration) return;
            if (!bg.hasMessages(MSG_UPDATE_NETWORK_SPEED)) return;
            bg.removeMessages(MSG_UPDATE_NETWORK_SPEED);
            bg.sendEmptyMessageDelayed(
                MSG_UPDATE_NETWORK_SPEED,
                StatusBarRefreshClock.nextPreSampleDelayMs(interval)
            );
        }
    }

    private synchronized void warnOnce(Throwable t) {
        if (warned) return;
        warned = true;
        Log.w("HyperCeiler", "NetworkSpeedSpacing: retaining system scheduling after hook failure", t);
    }

    private static final class RefreshState {
        final WeakReference<Object> controller;
        final WeakReference<Handler> bg;
        final WeakReference<Handler> ui;
        long visibilityGeneration;
        long startedCycle;
        long completedCycle;
        long handledCycle;
        long completedGeneration;
        long completedAt;
        int running;
        boolean posted;
        Message heldUiMessage;

        RefreshState(Object controller, Handler bg, Handler ui) {
            this.controller = new WeakReference<>(controller);
            this.bg = new WeakReference<>(bg);
            this.ui = new WeakReference<>(ui);
        }
    }

    private static final class Dispatch {
        final Object[] args;
        final RefreshState state;
        final boolean periodic;
        final long generation;
        final long cycle;
        final Dispatch previous;

        Dispatch(Object[] args, RefreshState state, boolean periodic, long generation,
                 long cycle, Dispatch previous) {
            this.args = args;
            this.state = state;
            this.periodic = periodic;
            this.generation = generation;
            this.cycle = cycle;
            this.previous = previous;
        }
    }

    private long getCustomInterval() {
        long cached = cachedIntervalMs;
        if (cached > 0L) return cached;
        cached = readCustomInterval();
        cachedIntervalMs = cached;
        return cached;
    }

    private long readCustomInterval() {
        int interval = PrefsBridge.getInt(KEY_UPDATE_SPACING, DEFAULT_INTERVAL);
        // The settings control permits 1.0–10.0 seconds. Corrupt/imported values
        // must not turn a SystemUI timer into a zero-delay or negative-delay loop.
        if (interval < MIN_INTERVAL || interval > MAX_INTERVAL) interval = DEFAULT_INTERVAL;
        return interval * 100L;
    }
}