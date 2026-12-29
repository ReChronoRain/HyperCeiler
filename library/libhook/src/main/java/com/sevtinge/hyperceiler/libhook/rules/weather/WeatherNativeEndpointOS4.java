/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.libhook.rules.weather;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;
import com.sevtinge.hyperceiler.libhook.BuildConfig;
import com.sevtinge.hyperceiler.libhook.base.BaseLoad;
import com.sevtinge.hyperceiler.libhook.base.FrameworkHookGate;
import com.sevtinge.hyperceiler.libhook.provider.WeatherPrefsSnapshot;
import com.sevtinge.hyperceiler.libhook.utils.api.ContextUtils;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicIntegerArray;

/** HWS1 configuration transport; transporting a setting does not implement its native consumer. */
public final class WeatherNativeEndpointOS4 {
    public static final int TRANSACTION_CODE = 0x00485753;
    public static final int ACK = 0x48575331;
    public static final int REPLY_BYTES = 48;
    private static final long LEASE_NS = 5_000_000_000L;
    private static final long ACTIVE_REFRESH_NS = 1_500_000_000L;
    // Give a transient failure one retry within the native client's one-second startup budget.
    private static final long QUICK_RETRY_NS = 250_000_000L;
    private static final long MAX_REFRESH_DELAY_NS = 30_000_000_000L;
    private static final String PACKAGE = "com.miui.weather2";
    private static final String[][] SPECS = WeatherPrefsSnapshot.specs();
    private static final Object WORKER_LOCK = new Object();
    // One query lane per module classloader, even when a retired provider query ignores interrupt.
    private static Thread worker;
    private static WeatherNativeEndpointOS4 owner;
    /** This endpoint runs in system_server, so the panel state is read from a local service. */
    private static volatile android.os.PowerManager powerManager;
    private final Object lock = new Object();
    private final CallerVerifier verifier;
    private static final String MODULE_PACKAGE = "com.sevtinge.hyperceiler";
    private static final String PREFS_URI = "content://com.sevtinge.hyperceiler.provider.sharedprefs/pref";
    private static final long PKG_CHECK_INTERVAL_NS = 2_000_000_000L;
    private volatile boolean retired;
    private volatile Published published;
    private volatile boolean observerActive;
    private volatile boolean dirty;
    private record PackageCheck(long at, Boolean enabled, boolean early) { }
    private volatile PackageCheck lastPackageCheck;
    private long epoch;
    private long revision;
    private long ticket;
    // Guarded by WORKER_LOCK. The queued PID remains set until the query finishes.
    private int refreshPid;
    private int lastRefreshPid;
    private boolean usedEarlyRetry;
    private boolean lastSuperseded;
    private long lastRefreshNs;
    private long retryDelayNs = ACTIVE_REFRESH_NS;
    // Keep 80 total debug messages. Each transport stage has four independent slots
    // so a busy display route or repeated denials cannot hide first verified demand.
    private static final int[] TRACE_LIMITS = {8, 8, 12, 16, 8, 8, 4, 4, 4, 4, 4};
    private final AtomicIntegerArray traceCounts = BuildConfig.DEBUG ? new AtomicIntegerArray(TRACE_LIMITS.length) : null;

    // Correlate native startup and worker timings in debug builds without logging
    // identities, provider data or preferences. Reserve independent slots so
    // display hints and retries cannot consume the publication/response logs.
    void trace(String event) {
        if (traceCounts == null || event == null) return;
        int group = switch (event) {
            case "published" -> 0;
            case "pending" -> 1;
            case "available" -> 2;
            case "display hint applied" -> 3;
            case "refresh failed" -> 4;
            case "route registered", "route unavailable", "transaction failed", "invalid frame",
                "unverified caller", "no system context", "package mismatch", "process mismatch",
                "identity unavailable", "display observer ready", "display route registered",
                "display route unavailable" -> 5;
            case "HWS1 transaction matched" -> 6;
            case "HWS1 parcels present" -> 7;
            case "HWS1 frame accepted" -> 8;
            case "HWS1 caller verified" -> 9;
            case "HWS1 reply written" -> 10;
            default -> -1;
        };
        if (group < 0) return;
        int limit = TRACE_LIMITS[group];
        if (traceCounts.get(group) < limit && traceCounts.getAndIncrement(group) < limit) {
            Log.d("HCWeather", event);
        }
    }

    @FunctionalInterface interface CallerVerifier { boolean isWeather(int uid, int pid); }
    private record Values(int level, int card, int blur, boolean allow, boolean frameworkAllow,
        String reason, FrameworkHookGate.Fingerprint framework) { }
    private record Published(int pid, Values values, long epoch, long revision, long deadline) { }
    private enum Refresh { PUBLISHED, SUPERSEDED, FAILED }
    public record Snapshot(int available, int flags, long epoch, long revision, long deadline,
        int deviceLevel, int cardType, int blur) { }

    public WeatherNativeEndpointOS4() { verifier = this::verifyWeatherProcess; }
    WeatherNativeEndpointOS4(CallerVerifier verifier) { this.verifier = verifier; }

    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    void activate() {
        synchronized (WORKER_LOCK) {
            if (retired || (owner != null && owner != this && !owner.retired)) return;
            owner = this;
        }
    }

    private static void startWorkerLocked() {
        if (worker != null) return;
        Thread next = new Thread(WeatherNativeEndpointOS4::workerLoop, "hc-weather-prefs");
        next.setDaemon(true);
        next.start();
        worker = next;
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    private void requestRefresh(int pid) {
        boolean interactive = screenInteractive();
        long now = SystemClock.elapsedRealtimeNanos();
        synchronized (WORKER_LOCK) {
            if (owner != this || retired || refreshPid != 0 || now <= 0) return;
            Published value = published;
            boolean cold = value == null || value.values() == null || value.pid() != pid;
            // When ContentObserver is active and no weather/auth preference changed, reuse the
            // authoritative in-memory snapshot instead of waking the module app every 1.5s.
            if (!cold && observerActive && !dirty) return;
            boolean changed = dirty;
            long delay = interactive || cold || changed ? retryDelayNs : MAX_REFRESH_DELAY_NS;
            // A newly verified process has a one-second startup window. Give it one
            // attempt during a previous process's long backoff. Even PID churn must
            // respect the global minimum interval and cannot reset repeated failures.
            if ((cold || changed) && delay == ACTIVE_REFRESH_NS) delay = QUICK_RETRY_NS;
            boolean early = lastRefreshNs > 0 && now - lastRefreshNs < delay;
            if (early && (pid == lastRefreshPid || usedEarlyRetry
                    || now - lastRefreshNs < QUICK_RETRY_NS)) return;
            startWorkerLocked();
            usedEarlyRetry = early;
            refreshPid = pid;
            WORKER_LOCK.notifyAll();
        }
    }

    private static boolean screenInteractive() {
        try {
            android.os.PowerManager manager = powerManager;
            if (manager == null) {
                final Context context = ContextUtils.getContextNoError(
                    ContextUtils.FlAG_ONLY_ANDROID);
                if (context == null) return true;
                manager = context.getSystemService(android.os.PowerManager.class);
                if (manager == null) return true;
                powerManager = manager;
            }
            return manager.isInteractive();
        } catch (RuntimeException | Error unavailable) {
            return true;
        }
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    private static void workerLoop() {
        Object registeredResolver = null;
        Object registeredObserver = null;
        WeatherNativeEndpointOS4 observedEndpoint = null;
        boolean retryObserver = false;
        try {
            for (;;) {
                final WeatherNativeEndpointOS4 current;
                final int pid;
                synchronized (WORKER_LOCK) {
                    while (owner != null && owner.refreshPid == 0) {
                        // Release a retired generation even when its replacement has no demand yet.
                        if (observedEndpoint != null && observedEndpoint != owner) return;
                        try { WORKER_LOCK.wait(); } catch (InterruptedException changedOwner) { }
                    }
                    current = owner;
                    if (current == null) return;
                    pid = current.refreshPid;
                    Thread.interrupted();
                }
                boolean newOwner = observedEndpoint != current;
                if (newOwner || retryObserver) {
                    unregisterPrefObserver(registeredResolver, registeredObserver, observedEndpoint);
                    registeredResolver = null;
                    registeredObserver = null;
                    observedEndpoint = current;
                    Object[] reg = registerPrefObserver(current);
                    // Retry once on the next already scheduled query, then keep the polling fallback.
                    retryObserver = newOwner && reg == null;
                    if (reg != null) {
                        registeredResolver = reg[0];
                        registeredObserver = reg[1];
                    }
                }
                final long started = SystemClock.elapsedRealtimeNanos();
                Refresh outcome = Refresh.FAILED;
                try {
                    outcome = current.refreshOnce(pid);
                    current.trace(outcome == Refresh.PUBLISHED ? "published" : "refresh failed");
                } finally {
                    synchronized (WORKER_LOCK) {
                        boolean refreshed = outcome == Refresh.PUBLISHED;
                        boolean superseded = outcome == Refresh.SUPERSEDED;
                        current.lastRefreshNs = refreshed ? started : SystemClock.elapsedRealtimeNanos();
                        if (refreshed) {
                            current.usedEarlyRetry = false;
                            current.retryDelayNs = ACTIVE_REFRESH_NS;
                        } else if (current.retryDelayNs == ACTIVE_REFRESH_NS) {
                            current.retryDelayNs = QUICK_RETRY_NS;
                        } else if (current.retryDelayNs == QUICK_RETRY_NS && superseded
                                && current.lastSuperseded && current.lastRefreshPid == pid) {
                            // Two valid rows invalidated by edits during the reads. Allow a
                            // single third poll at ~750 ms, then resume normal backoff.
                            current.retryDelayNs = 2 * QUICK_RETRY_NS;
                        } else {
                            current.retryDelayNs = Math.min(Math.max(current.retryDelayNs, ACTIVE_REFRESH_NS) * 2,
                                MAX_REFRESH_DELAY_NS);
                        }
                        current.lastRefreshPid = pid;
                        current.lastSuperseded = superseded;
                        current.refreshPid = 0;
                    }
                }
            }
        } finally {
            unregisterPrefObserver(registeredResolver, registeredObserver, observedEndpoint);
            synchronized (WORKER_LOCK) {
                if (worker == Thread.currentThread()) {
                    worker = null;
                    // A replacement may have queued demand between the null-owner check and finally.
                    if (owner != null && !owner.retired && owner.refreshPid != 0) startWorkerLocked();
                }
            }
        }
    }

    private static boolean isWeatherRelevantChange(Uri uri) {
        if (uri == null) return true;
        String path = uri.toString();
        int slash = path.lastIndexOf('/');
        String segment = slash >= 0 ? path.substring(slash + 1) : path;
        String key = segment.startsWith("prefs_key_") ? segment.substring("prefs_key_".length()) : segment;
        if ("pref".equals(key)) return true;
        for (String[] spec : SPECS) {
            if (spec[1].equals(key)) return true;
        }
        return false;
    }

    private static Object[] registerPrefObserver(WeatherNativeEndpointOS4 endpoint) {
        try {
            Context context = ContextUtils.getContextNoError(ContextUtils.FlAG_ONLY_ANDROID);
            if (context == null) return null;
            Object[] pair = WeatherPrefObserverOS4.register(context, PREFS_URI,
                WeatherNativeEndpointOS4::isWeatherRelevantChange, endpoint::onPreferenceChanged);
            if (pair != null) {
                synchronized (endpoint.lock) {
                    if (!endpoint.retired) {
                        // A row fetched before registration may have missed changes. Never extend it.
                        if (endpoint.published != null && endpoint.published.values() != null)
                            endpoint.onPreferenceChanged();
                        endpoint.observerActive = true;
                        return pair;
                    }
                }
                unregisterPrefObserver(pair[0], pair[1], endpoint);
            }
        } catch (Throwable unavailable) {
            endpoint.observerActive = false;
        }
        return null;
    }

    private static void unregisterPrefObserver(Object resolver, Object observer, WeatherNativeEndpointOS4 endpoint) {
        if (endpoint != null) endpoint.observerActive = false;
        if (resolver == null || observer == null) return;
        try {
            WeatherPrefObserverOS4.unregister(resolver, observer);
        } catch (Throwable ignored) {
        }
    }

    /** Permanent retirement: an old query can never reactivate this generation. No blocking join. */
    public void retire() {
        synchronized (lock) {
            retired = true;
            ++ticket;
            invalidateLocked();
        }
        synchronized (WORKER_LOCK) {
            if (owner == this) {
                owner = null;
                if (worker != null) worker.interrupt();
            }
        }
    }

    private void invalidateLocked() {
        if (epoch == 0 || revision == Long.MAX_VALUE) { published = null; return; }
        Published previous = published;
        published = new Published(previous == null ? 0 : previous.pid(), null, epoch, ++revision, 0);
    }

    // A notification may arrive while ContentResolver.query is returning an older
    // cursor. Revoke both that query and the cached lease before the next poll.
    private void onPreferenceChanged() {
        synchronized (lock) {
            if (retired) return;
            dirty = true;
            if (ticket != Long.MAX_VALUE) ++ticket;
            invalidateLocked();
        }
    }

    boolean refreshFromProvider(int pid) {
        return refreshOnce(pid) == Refresh.PUBLISHED;
    }

    private Refresh refreshOnce(int pid) {
        final long attempt;
        synchronized (lock) {
            if (retired) return Refresh.FAILED;
            if (ticket == Long.MAX_VALUE || revision == Long.MAX_VALUE) {
                invalidateLocked();
                return Refresh.FAILED;
            }
            // Consume only changes seen before this query. A later notification
            // increments ticket, so this query cannot publish its stale row.
            dirty = false;
            attempt = ++ticket;
        }
        final long started = SystemClock.elapsedRealtimeNanos();
        Refresh outcome;
        try { outcome = refresh(pid, attempt, started); }
        catch (RuntimeException | Error unavailable) { outcome = Refresh.FAILED; }
        synchronized (lock) {
            if (outcome != Refresh.PUBLISHED && ticket == attempt && !retired) invalidateLocked();
        }
        return outcome;
    }

    private Refresh refresh(int pid, long attempt, long started) {
        if (started <= 0 || started > Long.MAX_VALUE - LEASE_NS) return Refresh.FAILED;
        Values values = queryProviderValues();
        if (values == null) return Refresh.FAILED;
        long nonce = UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE;
        if (nonce == 0) nonce = 1;
        synchronized (lock) {
            long now = SystemClock.elapsedRealtimeNanos();
            if (retired || revision == Long.MAX_VALUE
                || now < started || now >= started + LEASE_NS) return Refresh.FAILED;
            if (dirty && ticket != attempt) return Refresh.SUPERSEDED;
            if (dirty || ticket != attempt) return Refresh.FAILED;
            if (epoch == 0) epoch = nonce;
            published = new Published(pid, values, epoch, ++revision, started + LEASE_NS);
        }
        return Refresh.PUBLISHED;
    }

    private static Values queryProviderValues() {
        final Context context = ContextUtils.getContextNoError(ContextUtils.FlAG_ONLY_ANDROID);
        if (context == null || context.getContentResolver() == null) return null;
        Object[] row = new Object[SPECS.length];
        try (Cursor cursor = context.getContentResolver().query(Uri.parse(
                "content://com.sevtinge.hyperceiler.provider.sharedprefs/weather_config"),
                null, null, null, null)) {
            if (!isProviderSchema(cursor)) return null;
            for (int i = 0; i < SPECS.length; i++) {
                int c = i + 1;
                if (!SPECS[i][1].equals(cursor.getColumnName(c))) return null;
                row[i] = readColumn(cursor, c, SPECS[i][0]);
            }
        }
        return decodeValues(row);
    }

    private static boolean isProviderSchema(Cursor cursor) {
        return !(cursor == null || cursor.getCount() != 1 || !cursor.moveToFirst()
                || cursor.getColumnCount() != SPECS.length + 1
                || !"schema".equals(cursor.getColumnName(0))
                || cursor.getType(0) != Cursor.FIELD_TYPE_INTEGER
                || cursor.getInt(0) != WeatherPrefsSnapshot.SCHEMA);
    }

    private static Object readColumn(Cursor cursor, int column, String type) {
        if (cursor.isNull(column)) return null;
        if ("text".equals(type)) {
            if (cursor.getType(column) != Cursor.FIELD_TYPE_STRING)
                throw new IllegalArgumentException("Weather text column has unexpected type");
            return cursor.getString(column);
        }
        if (cursor.getType(column) != Cursor.FIELD_TYPE_INTEGER)
            throw new IllegalArgumentException("Weather numeric column has unexpected type");
        long value = cursor.getLong(column);
        if ("long".equals(type)) return value;
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Weather integer column is out of range");
        return (int) value;
    }

    private static Values decodeValues(Object[] row) {
        int level = number(row[0], 3);
        int card = number(row[1], 0);
        int blur = number(row[2], 0);
        int allow = number(row[3], 0);
        int frameworkAllow = number(row[4], 1);
        if (!validPayload(level, card, blur) || !bit(allow) || !bit(frameworkAllow)) return null;
        return new Values(level, card, blur, allow == 1, frameworkAllow == 1,
            (String) row[5], new FrameworkHookGate.Fingerprint((String) row[6], (String) row[7],
                row[8] == null ? Long.MIN_VALUE : (Long) row[8]));
    }

    private static int number(Object value, int fallback) { return value == null ? fallback : (Integer) value; }
    private static boolean bit(int n) { return n == 0 || n == 1; }
    private static boolean validPayload(int level, int card, int blur) {
        return level >= 0 && level <= 3 && (card == 0 || card == 2 || card == 3) && bit(blur);
    }
    private static Snapshot unavailable(Published value) {
        return new Snapshot(0, 0, value == null ? 0 : value.epoch(),
            value == null ? 0 : value.revision(), 0, 3, 0, 0);
    }

    Snapshot readSnapshot(int pid) {
        Snapshot result = tryReadSnapshot(pid);
        if (result != null) return result;
        result = tryReadSnapshot(pid);
        return result == null ? unavailable(published) : result;
    }

    /** Null requests one retry after retirement or a concurrent publication. */
    // A refreshed record with equal contents is still a new publication; validate its identity.
    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    private Snapshot tryReadSnapshot(int pid) {
        Published value = published;
        long now = SystemClock.elapsedRealtimeNanos();
        long deadline = effectiveDeadline(value, pid, now);
        if (deadline <= 0) return unavailable(value);
        Values v = value.values();
        boolean allowed = isAllowed(v);
        long finished = SystemClock.elapsedRealtimeNanos();
        if (retired || published != value) return null;
        if (finished < now || finished >= deadline) return unavailable(value);
        if (!allowed) return new Snapshot(1, 0, value.epoch(), value.revision(), 0, 3, 0, 0);
        return new Snapshot(1, 1, value.epoch(), value.revision(), deadline,
            v.level(), v.card(), v.blur());
    }

    private long effectiveDeadline(Published value, int pid, long now) {
        if (value == null || value.pid() != pid || now < value.deadline() - LEASE_NS) return 0;
        boolean live = isLeaseLive(value, now);
        if (live && value.deadline() - now > ACTIVE_REFRESH_NS) return value.deadline();
        if (observerActive && !dirty && !retired && value.values() != null
            && now > 0 && now <= Long.MAX_VALUE - LEASE_NS) {
            Boolean enabled = modulePackageStatus(live);
            if (Boolean.FALSE.equals(enabled)) {
                synchronized (lock) {
                    if (published == value) invalidateLocked();
                }
                return 0;
            }
            // Cover just the next regular client poll plus its retry. Never renew early
            // on an inconclusive package check or without active preference observation.
            if (live) return Boolean.TRUE.equals(enabled)
                ? now + ACTIVE_REFRESH_NS + QUICK_RETRY_NS : value.deadline();
            return now + LEASE_NS;
        }
        return live ? value.deadline() : 0;
    }

    private Boolean modulePackageStatus(boolean early) {
        long now = System.nanoTime();
        PackageCheck previous = lastPackageCheck;
        // A check near the first expiry must never replace the check after expiry.
        if (previous != null && previous.early() == early && now - previous.at() < PKG_CHECK_INTERVAL_NS) {
            return previous.enabled();
        }
        Boolean enabled = null;
        try {
            Context context = ContextUtils.getContextNoError(ContextUtils.FlAG_ONLY_ANDROID);
            if (context != null) {
                Object pm = context.getPackageManager();
                if (pm != null) {
                    java.lang.reflect.Method getAppInfo = pm.getClass().getMethod(
                        "getApplicationInfo", String.class, int.class);
                    Object info = getAppInfo.invoke(pm, MODULE_PACKAGE, 0);
                    if (info != null) {
                        enabled = info.getClass().getField("enabled").getBoolean(info);
                    }
                }
            }
        } catch (java.lang.reflect.InvocationTargetException target) {
            if (target.getCause() instanceof android.content.pm.PackageManager.NameNotFoundException) enabled = false;
        } catch (ReflectiveOperationException | RuntimeException | Error unavailable) {
            // Keep the existing post-expiry fallback, but never grant an early renewal on unknown status.
        }
        lastPackageCheck = new PackageCheck(now, enabled, early);
        return enabled;
    }

    private boolean isLeaseLive(Published value, long now) {
        return !retired && value != null && value.values() != null && now > 0
            && now < value.deadline() && value.deadline() - now <= LEASE_NS;
    }

    private static boolean isAllowed(Values values) {
        return values.allow() && FrameworkHookGate.isAllowed(values.frameworkAllow(), values.reason(),
            () -> {
                var current = BaseLoad.getXposed();
                return current == null ? null : new FrameworkHookGate.Fingerprint(
                    current.getFrameworkName(), current.getFrameworkVersion(), current.getFrameworkVersionCode());
            }, values::framework);
    }

    boolean verifiedWeatherCaller(int uid, int pid) {
        return !retired && uid >= 10000 && pid > 0 && verifier.isWeather(uid, pid);
    }

    public Snapshot receive(Parcel data, int flags) {
        data.enforceInterface("android.view.IWindowManager");
        if ((flags & IBinder.FLAG_ONEWAY) != 0 || data.dataAvail() != 0) {
            trace("invalid frame");
            return unavailable(null);
        }
        trace("HWS1 frame accepted");
        int uid = Binder.getCallingUid();
        int pid = Binder.getCallingPid();
        if (!verifiedWeatherCaller(uid, pid)) {
            trace("unverified caller");
            return unavailable(null);
        }
        trace("HWS1 caller verified");
        requestRefresh(pid);
        Snapshot reply = readSnapshot(pid);
        trace(reply.available() == 0 ? "pending" : "available");
        return reply;
    }

    /** Fixed wire, neutral default level=3 (level=0 would incorrectly force low). */
    public static void writeReply(Parcel reply, Snapshot result) {
        Snapshot value = result;
        if (value == null || !bit(value.available()) || !bit(value.flags())
            || value.epoch() < 0 || value.revision() < 0
            || (value.epoch() == 0) != (value.revision() == 0)
            || (value.available() == 1 && value.epoch() == 0)
            || (value.flags() == 1 && (value.available() != 1 || value.deadline() <= 0
                || !validPayload(value.deviceLevel(), value.cardType(), value.blur())))) value = unavailable(null);
        if (value.flags() == 0) value = new Snapshot(value.available(), 0, value.epoch(), value.revision(), 0, 3, 0, 0);
        reply.setDataSize(0);
        reply.setDataPosition(0);
        reply.writeInt(ACK);
        reply.writeInt(value.available());
        reply.writeInt(value.flags());
        reply.writeLong(value.epoch());
        reply.writeLong(value.revision());
        reply.writeLong(value.deadline());
        reply.writeInt(value.deviceLevel());
        reply.writeInt(value.cardType());
        reply.writeInt(value.blur());
    }

    private boolean verifyWeatherProcess(int uid, int pid) {
        try {
            Context context = ContextUtils.getContextNoError(ContextUtils.FlAG_ONLY_ANDROID);
            if (context == null || context.getPackageManager() == null) {
                trace("no system context");
                return false;
            }
            String[] packages = context.getPackageManager().getPackagesForUid(uid);
            boolean owned = false;
            if (packages != null) for (String name : packages) if (PACKAGE.equals(name)) owned = true;
            if (!owned) {
                trace("package mismatch");
                return false;
            }
            byte[] bytes = new byte[64];
            try (FileInputStream input = new FileInputStream("/proc/" + pid + "/cmdline")) {
                boolean matches = exactProcess(bytes, input.read(bytes));
                if (!matches) trace("process mismatch");
                return matches;
            }
        } catch (IOException | RuntimeException unavailable) {
            trace("identity unavailable");
            return false;
        }
    }

    static boolean exactProcess(byte[] bytes, int count) {
        byte[] expected = PACKAGE.getBytes(StandardCharsets.US_ASCII);
        if (count <= expected.length || count > bytes.length || bytes[expected.length] != 0) return false;
        for (int i = 0; i < expected.length; i++) if (bytes[i] != expected[i]) return false;
        return true;
    }
}
