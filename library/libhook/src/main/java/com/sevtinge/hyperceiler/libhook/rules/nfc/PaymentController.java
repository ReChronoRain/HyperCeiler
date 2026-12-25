// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.nfc;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.nfc.NfcAdapter;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.Process;
import android.util.Log;

import com.sevtinge.hyperceiler.common.utils.NfcPayment;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/** Runs only in the owner NFC process. The NFC callback never queries tasks or writes settings. */
final class PaymentController implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final String TAG = "HyperCeiler.NfcPayment";
    private final Context context;
    private final SharedPreferences prefs;
    private final PaymentServices services;
    private final PaymentSession session = new PaymentSession();
    private final PaymentEvents events = new PaymentEvents();
    private final HandlerThread thread = new HandlerThread(TAG, Process.THREAD_PRIORITY_BACKGROUND);
    private final Handler worker;
    private final AtomicLong revision = new AtomicLong();
    private volatile boolean closed;
    private volatile boolean enabled;
    // Worker-thread state. Cache only the system list, never the current secure setting.
    private List<String> options = List.of();
    private String preset = "";
    private final Runnable refresh = () -> refresh(true);
    private final Runnable retryRefresh = () -> refresh(false);
    private final Runnable settle = () -> apply(true);
    private final Runnable retrySettle = () -> apply(false);

    PaymentController(Context context, SharedPreferences prefs) {
        this.context = context;
        this.prefs = prefs;
        services = new PaymentServices(context);
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    synchronized void start() {
        if (closed) return;
        context.registerReceiver(query, new IntentFilter(NfcPayment.QUERY),
            "hyperceiler.permission.WRITE_SETTINGS", worker, Context.RECEIVER_EXPORTED);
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
        onSharedPreferenceChanged(prefs, null);
    }

    private final BroadcastReceiver query = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (closed || !isOrderedBroadcast() || !NfcPayment.QUERY.equals(intent.getAction())) return;
            try {
                String current = services.current();
                Bundle data = new Bundle();
                var available = services.options(current);
                data.putStringArrayList(NfcPayment.COMPONENTS, available);
                if (enabled && !available.equals(options)) scheduleRefresh(0);
                data.putString(NfcPayment.CURRENT, current);
                setResult(Activity.RESULT_OK, null, data);
            } catch (Exception | LinkageError error) {
                Log.w(TAG, "Cannot read NFC payment options", error);
            }
        }
    };

    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (closed || !enabled) return;
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)
                || (NfcAdapter.ACTION_ADAPTER_STATE_CHANGED.equals(action)
                    && intent.getIntExtra(NfcAdapter.EXTRA_ADAPTER_STATE, -1) == NfcAdapter.STATE_OFF)) {
                stopSession();
            } else {
                scheduleRefresh(500);
            }
        }
    };

    @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        if (closed || (key != null && !NfcPayment.ENABLED.equals(key) && !NfcPayment.PRESET.equals(key))) return;
        try {
            enabled = prefs.getBoolean(NfcPayment.ENABLED, false);
        } catch (ClassCastException badPreference) {
            enabled = false;
        }
        revision.incrementAndGet();
        scheduleRefresh(0);
    }

    private void scheduleRefresh(long delay) {
        worker.removeCallbacks(refresh);
        worker.removeCallbacks(retryRefresh);
        worker.postDelayed(refresh, delay);
    }

    private void refresh(boolean retry) {
        if (closed) return;
        try {
            if (!enabled || !context.getSystemService(PowerManager.class).isInteractive()) {
                stopSession();
                return;
            }
            String selected = prefs.getString(NfcPayment.PRESET, "");
            List<String> available = services.options(services.current());
            if (!available.contains(selected)) {
                stopSession();
                return;
            }
            Map<String, Integer> uids = new HashMap<>();
            for (String component : available) {
                String pkg = component.substring(0, component.indexOf('/'));
                try {
                    int uid = context.getPackageManager().getPackageUid(pkg, 0);
                    if (uid != Process.myUid()) uids.put(pkg, uid);
                } catch (PackageManager.NameNotFoundException ignored) {
                    // Uninstalled between the NFC query and the package lookup.
                }
            }
            if (closed || !enabled) return;
            preset = selected;
            options = available;
            events.reset(uids, topPackage());
            scheduleSettle();
        } catch (Exception | LinkageError error) {
            if (retry) worker.postDelayed(retryRefresh, 1500);
            else {
                stopSession();
                Log.w(TAG, "Cannot refresh NFC payment services", error);
            }
        }
    }

    void onImportance(int uid, boolean foreground) {
        if (enabled && !closed && events.change(uid, foreground)) scheduleSettle();
    }

    private void scheduleSettle() {
        revision.incrementAndGet();
        worker.removeCallbacks(settle);
        worker.removeCallbacks(retrySettle);
        worker.postDelayed(settle, 150);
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
        try {
            String top = null;
            if (!closed && enabled && events.hasForeground()) {
                top = events.match(topPackage());
                if (top == null && retry) {
                    // A UID can enter the foreground before the new task is visible.
                    worker.postDelayed(retrySettle, 300);
                    return;
                }
            }
            if (top == null && !session.active()) return;
            String current = services.current();
            if (version != revision.get()) return;
            session.update(top, preset, options, current, target -> {
                if (target.equals(session.verifiedPreset()) && !services.installed(target)) return false;
                if (!Objects.equals(current, services.current()) || version != revision.get()) return false;
                if (!services.write(target)) throw new IllegalStateException("Secure setting write failed");
                return true;
            });
        } catch (Exception | LinkageError error) {
            if (retry && !closed && version == revision.get()) worker.postDelayed(retrySettle, 500);
            else Log.w(TAG, "Cannot switch NFC payment service", error);
        }
    }

    private void stopSession() {
        events.reset(Map.of(), null);
        revision.incrementAndGet();
        worker.removeCallbacks(settle);
        worker.removeCallbacks(retrySettle);
        apply(false);
    }

    synchronized void close() {
        if (closed) return;
        closed = true;
        enabled = false;
        revision.incrementAndGet();
        prefs.unregisterOnSharedPreferenceChangeListener(this);
        for (BroadcastReceiver receiver : List.of(query, changes)) {
            try {
                context.unregisterReceiver(receiver);
            } catch (IllegalArgumentException ignored) {
                // Initialization may have stopped before both receivers were registered.
            }
        }
        worker.post(() -> {
            stopSession();
            thread.quitSafely();
        });
    }
}
