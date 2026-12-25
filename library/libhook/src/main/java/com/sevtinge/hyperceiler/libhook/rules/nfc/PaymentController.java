// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.nfc;

import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.nfc.NfcAdapter;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.Process;

import com.sevtinge.hyperceiler.common.log.ModuleLog;
import com.sevtinge.hyperceiler.common.utils.NfcPayment;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/** Runs only in the owner NFC process. The NFC callback never queries tasks or writes settings. */
final class PaymentController implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final String TAG = NfcPayment.TAG;
    private static final long STATE_SETTLE_MS = 500;
    private static final long REFRESH_RETRY_MS = 1500;
    private static final long FOREGROUND_SETTLE_MS = 150;
    private static final long TOP_TASK_RETRY_MS = 300;
    private static final long SWITCH_RETRY_MS = 500;

    private final Context context;
    private final SharedPreferences prefs;
    private final PaymentServices services;
    private final PaymentSession session = new PaymentSession();
    private final PaymentEvents events = new PaymentEvents();
    private final HandlerThread thread = new HandlerThread(TAG, Process.THREAD_PRIORITY_BACKGROUND);
    private final Handler worker;
    private final PaymentEndpoint endpoint;
    private final PaymentUidObserver observer;
    private final AtomicLong revision = new AtomicLong();
    private volatile boolean closed;
    private volatile boolean enabled;
    private volatile boolean ready;

    // Worker-thread state. Cache only the system list, never the current secure setting.
    private int runtimeError;
    private List<String> options = List.of();
    private String preset = "";
    private final Runnable refreshTask = () -> refresh(true);
    private final Runnable retryRefresh = () -> refresh(false);
    private final Runnable settle = () -> apply(true);
    private final Runnable retrySettle = () -> apply(false);

    PaymentController(Context context, SharedPreferences prefs) {
        this.context = context;
        this.prefs = prefs;
        services = new PaymentServices(context);
        thread.start();
        worker = new Handler(thread.getLooper());
        endpoint = new PaymentEndpoint(context, worker, this::snapshot);
        observer = new PaymentUidObserver(context.getSystemService(ActivityManager.class), this::onImportance);
    }

    void start() {
        if (closed) return;
        endpoint.start();
        try {
            registerChanges();
            ready = true;
            onSharedPreferenceChanged(prefs, null);
        } catch (RuntimeException | LinkageError error) {
            // A failure in event setup must not take down the settings endpoint.
            ready = false;
            ModuleLog.w(TAG, "Cannot monitor NFC state or preferences", error);
        }
    }

    private void registerChanges() {
        IntentFilter state = new IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED);
        state.addAction(Intent.ACTION_USER_UNLOCKED);
        state.addAction(Intent.ACTION_SCREEN_OFF);
        state.addAction(Intent.ACTION_USER_PRESENT);
        context.registerReceiver(changes, state, null, worker, Context.RECEIVER_NOT_EXPORTED);
        IntentFilter packages = new IntentFilter();
        packages.addAction(Intent.ACTION_PACKAGE_ADDED);
        packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
        packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
        packages.addDataScheme("package");
        context.registerReceiver(changes, packages, null, worker, Context.RECEIVER_NOT_EXPORTED);
        prefs.registerOnSharedPreferenceChangeListener(this);
    }

    private Bundle snapshot() {
        Bundle data = new Bundle();
        int status = ready ? runtimeError : NfcPayment.OBSERVER_FAILED;
        String current = null;
        try {
            current = services.current();
            data.putString(NfcPayment.CURRENT, current);
        } catch (RuntimeException | LinkageError error) {
            status = NfcPayment.SETTINGS_FAILED;
            ModuleLog.w(TAG, "Cannot read current NFC setting", error);
        }
        try {
            var available = services.options(current);
            if (available == null) {
                status = NfcPayment.NFC_DISABLED;
            } else {
                data.putStringArrayList(NfcPayment.COMPONENTS, available);
                if (enabled && (!available.equals(options) || runtimeError != NfcPayment.OK)) {
                    scheduleRefresh(0);
                }
            }
        } catch (Exception | LinkageError error) {
            status = NfcPayment.REGISTRY_FAILED;
            ModuleLog.w(TAG, "Cannot read NFC payment registry", error);
        }
        data.putInt(NfcPayment.ERROR, status);
        return data;
    }

    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (closed || !enabled) return;
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)
                || (NfcAdapter.ACTION_ADAPTER_STATE_CHANGED.equals(action)
                    && intent.getIntExtra(NfcAdapter.EXTRA_ADAPTER_STATE, -1) == NfcAdapter.STATE_OFF)) {
                stopSession();
            } else {
                scheduleRefresh(STATE_SETTLE_MS);
            }
        }
    };

    @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if (closed || !ready) return;
        if (key != null && !NfcPayment.ENABLED.equals(key) && !NfcPayment.PRESET.equals(key)) return;
        try {
            enabled = prefs.getBoolean(NfcPayment.ENABLED, false);
        } catch (ClassCastException badPreference) {
            enabled = false;
        }
        revision.incrementAndGet();
        scheduleRefresh(0);
    }

    private void scheduleRefresh(long delay) {
        worker.removeCallbacks(refreshTask);
        worker.removeCallbacks(retryRefresh);
        worker.postDelayed(refreshTask, delay);
    }

    private void refresh(boolean retry) {
        if (closed) return;
        int stage = NfcPayment.REGISTRY_FAILED;
        try {
            if (!enabled || !context.getSystemService(PowerManager.class).isInteractive()) {
                runtimeError = NfcPayment.OK;
                stopSession();
                return;
            }
            String selected = prefs.getString(NfcPayment.PRESET, "");
            stage = NfcPayment.SETTINGS_FAILED;
            String current = services.current();
            stage = NfcPayment.REGISTRY_FAILED;
            List<String> available = services.options(current);
            if (available == null || !available.contains(selected)) {
                runtimeError = NfcPayment.OK;
                stopSession();
                return;
            }
            Map<String, Integer> uids = services.packageUids(available);
            if (closed || !enabled) return;
            stage = NfcPayment.OBSERVER_FAILED;
            observer.watch(uids.values());
            stage = NfcPayment.TASKS_FAILED;
            preset = selected;
            options = available;
            events.reset(uids, topPackage());
            runtimeError = NfcPayment.OK;
            scheduleSettle();
        } catch (Exception | LinkageError error) {
            runtimeError = stage;
            if (retry) worker.postDelayed(retryRefresh, REFRESH_RETRY_MS);
            else {
                stopSession();
                ModuleLog.w(TAG, "Cannot refresh NFC payment services", error);
            }
        }
    }

    private void onImportance(int uid, boolean foreground) {
        if (enabled && !closed && events.change(uid, foreground)) scheduleSettle();
    }

    private void scheduleSettle() {
        cancelSwitch();
        worker.postDelayed(settle, FOREGROUND_SETTLE_MS);
    }

    private void cancelSwitch() {
        revision.incrementAndGet();
        worker.removeCallbacks(settle);
        worker.removeCallbacks(retrySettle);
    }

    @SuppressWarnings("deprecation")
    private String topPackage() throws ReflectiveOperationException {
        // The NFC service has REAL_GET_TASKS. A UID alone cannot identify a shared-UID app.
        var tasks = context.getSystemService(ActivityManager.class).getRunningTasks(1);
        if (tasks.isEmpty()) return null;
        var task = tasks.get(0);
        if (task.topActivity == null || task.getClass().getField("userId").getInt(task) != 0) return null;
        return task.topActivity.getPackageName();
    }

    private void apply(boolean retry) {
        long version = revision.get();
        int stage = NfcPayment.TASKS_FAILED;
        try {
            String top = null;
            if (!closed && enabled && events.hasForeground()) {
                top = events.match(topPackage());
                if (top == null && retry) {
                    // A UID can enter the foreground before the new task is visible.
                    worker.postDelayed(retrySettle, TOP_TASK_RETRY_MS);
                    return;
                }
            }
            if (top == null && !session.active()) return;
            stage = NfcPayment.SETTINGS_FAILED;
            String current = services.current();
            if (version != revision.get()) return;
            session.update(top, preset, options, current, target -> writeIfUnchanged(target, current, version));
        } catch (Exception | LinkageError error) {
            if (retry && !closed && version == revision.get()) worker.postDelayed(retrySettle, SWITCH_RETRY_MS);
            else {
                runtimeError = stage;
                ModuleLog.w(TAG, "Cannot switch NFC payment service", error);
            }
        }
    }

    private boolean writeIfUnchanged(String target, String current, long version) {
        if (target.equals(session.verifiedPreset()) && !services.installed(target)) return false;
        if (!Objects.equals(current, services.current()) || version != revision.get()) return false;
        if (!services.write(target)) throw new IllegalStateException("Secure setting write failed");
        return true;
    }

    private void stopSession() {
        events.reset(Map.of(), null);
        try {
            observer.stop();
        } catch (Exception | LinkageError error) {
            ModuleLog.w(TAG, "Cannot unregister NFC foreground listener", error);
        }
        cancelSwitch();
        apply(false);
    }

    void close() {
        if (closed) return;
        closed = true;
        enabled = false;
        revision.incrementAndGet();
        endpoint.close();
        try {
            if (ready) prefs.unregisterOnSharedPreferenceChangeListener(this);
        } catch (RuntimeException error) {
            ModuleLog.w(TAG, "Cannot unregister NFC preference listener", error);
        }
        try {
            context.unregisterReceiver(changes);
        } catch (IllegalArgumentException ignored) {
            // Initialization may have stopped before the receiver was registered.
        }
        worker.post(() -> {
            stopSession();
            thread.quitSafely();
        });
    }
}
