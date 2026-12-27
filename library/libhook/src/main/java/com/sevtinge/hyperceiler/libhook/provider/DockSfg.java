/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.libhook.provider;

import android.app.Application;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import com.sevtinge.hyperceiler.common.log.ModuleLog;
import com.sevtinge.hyperceiler.libhook.BuildConfig;
import com.sevtinge.hyperceiler.libhook.rules.home.dock.DockGlassPreset;

import org.lsposed.hiddenapibypass.HiddenApiBypass;

import java.util.WeakHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * HyperLight SFG v1 exposes the SystemUI preset. Use DEFAULT brightness and no tint
 * for the Dock. The separate launcher preset is outside this API.
 * @see <a href="https://github.com/KiminonawaResa/HyperLight/tree/main/HyperLight%20SFG%20API">SFG v1 reference client</a>
 */
final class DockSfg {
    private static final int TAG = 0x484C5347;
    private static final int BACKGROUND_RADIUS = 120;
    private static final Uri ENABLED = Uri.parse("content://" + BuildConfig.APP_MODULE_ID
            + ".provider.sharedprefs/boolean/prefs_key_home_dock_hyperlight_sfg");
    private static final Uri API = Uri.parse("content://com.kiminonawa.HyperLight.provider.softglass");
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    // Serialize stop/start during resize and let the worker exit after renderer retirement.
    private static final Executor IO = new ThreadPoolExecutor(0, 1, 30, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(), r -> new Thread(r, "HC-DockSfg"));
    // Renderer main thread only. Values are wallpaper brightness, not UI night mode.
    private static final WeakHashMap<View, Boolean> views = new WeakHashMap<>();
    private static Connection connection;
    private static Snapshot snapshot;

    private DockSfg() {}

    static void bind(View view, View backdrop) {
        if (!views.containsKey(view)) {
            views.put(view, false);
            view.addOnAttachStateChangeListener(DETACH);
        }
        mark(view, backdrop);
        if (connection == null) {
            connection = new Connection(view.getContext());
            IO.execute(connection::start);
        }
    }

    private static void mark(View view, View backdrop) {
        Boolean managed = snapshot == null ? null : Boolean.TRUE;
        view.setTag(TAG, managed);
        backdrop.setTag(TAG, managed);
    }

    private static final View.OnAttachStateChangeListener DETACH = new View.OnAttachStateChangeListener() {
        @Override public void onViewAttachedToWindow(View v) {
            // bind() is called after the renderer attaches its hardware-accelerated view.
        }
        @Override public void onViewDetachedFromWindow(View v) {
            v.removeOnAttachStateChangeListener(this);
            views.remove(v);
            if (views.isEmpty()) {
                IO.execute(connection::stop);
                connection = null;
                snapshot = null;
            }
        }
    };

    private static final class Connection extends ContentObserver {
        final ContentResolver resolver;
        final PackageManager packages;
        final Bundle identity = new Bundle();
        // Like the other live Dock controls, follow the committed physical preference.
        // Both SystemUI and the native :home_glass host can observe this URI.
        final ContentObserver preference = new ContentObserver(MAIN) {
            @Override public void onChange(boolean selfChange) {
                if (connection == Connection.this) IO.execute(Connection.this::syncEnabled);
            }
        };
        private boolean enabled; // Accessed only on the serial IO worker.
        final Runnable refresh = () -> {
            if (connection == this) IO.execute(this::read);
        };

        Connection(Context context) {
            super(MAIN);
            resolver = context.getContentResolver();
            packages = context.getPackageManager();
            identity.putString("client_package", BuildConfig.APP_MODULE_ID);
            identity.putString("client_name", "HyperCeiler Dock");
            identity.putString("client_process", Application.getProcessName());
        }

        void start() {
            try {
                resolver.registerContentObserver(ENABLED, false, preference);
            } catch (RuntimeException unavailable) {
                // Still read the setting when creating the Dock.
            }
            syncEnabled();
        }

        private boolean isEnabled() {
            try (Cursor cursor = resolver.query(ENABLED, null, null, null, null)) {
                return cursor != null && cursor.moveToFirst() && cursor.getInt(0) == 1;
            } catch (RuntimeException unavailable) {
                return false;
            }
        }

        private void syncEnabled() {
            boolean requested = isEnabled();
            if (requested == enabled) return;
            if (!requested) {
                disconnect();
                return;
            }
            enabled = true;
            try {
                identity.putString("client_version", packages.getPackageInfo(BuildConfig.APP_MODULE_ID,
                        PackageManager.PackageInfoFlags.of(0)).versionName);
            } catch (PackageManager.NameNotFoundException | SecurityException ignored) {
                // The renderer may not have visibility of the module package. Version is optional.
            }
            try {
                resolver.registerContentObserver(Uri.withAppendedPath(API, "snapshot"), false, this);
            } catch (RuntimeException unavailable) {
                // The provider may be absent. Still try the initial snapshot.
            }
            read();
        }

        @Override public void onChange(boolean selfChange) {
            if (!MAIN.hasCallbacks(refresh)) MAIN.postDelayed(refresh, 16);
        }

        void read() {
            if (!enabled) return;
            Snapshot result = null;
            try {
                result = Snapshot.from(resolver.call(API, "get_snapshot", null, identity));
            } catch (RuntimeException unavailable) {
                // Fall back to the original launcher material.
            }
            publish(result);
        }

        private void publish(Snapshot next) {
            MAIN.post(() -> {
                if (connection == this) update(next);
            });
        }

        void stop() {
            try { resolver.unregisterContentObserver(preference); } catch (RuntimeException ignored) {}
            if (enabled) disconnect();
        }

        private void disconnect() {
            enabled = false;
            publish(null);
            try { resolver.unregisterContentObserver(this); } catch (RuntimeException ignored) {}
            try { resolver.call(API, "unregister_client", null, identity); } catch (RuntimeException ignored) {}
        }
    }

    // Decode provider data on the worker. Only validated values reach the renderer.
    private record Snapshot(long revision, int glassPercent, int backgroundPercent,
                            float[] light, float[] dark) {
        static Snapshot from(Bundle b) {
            if (b == null || b.getInt("api_version") != 1 || !b.getBoolean("soft_glass_enabled")) return null;
            int glass = b.getInt("glass_blur_percent", 100);
            int background = b.getInt("background_blur_percent", 100);
            if (!validPercent(glass) || !validPercent(background)) return null;
            if (!valid(b.getFloatArray("slot_offsets"))
                    || (b.getBoolean("unify_enabled") && !valid(b.getFloatArray("unified_base_params")))) return null;
            float[] light = tune(b, true);
            float[] dark = tune(b, false);
            if (!valid(light) || !valid(dark)) return null;
            return new Snapshot(b.getLong("revision"), glass, background, light, dark);
        }

        private static boolean validPercent(int percent) {
            return percent >= 0 && percent <= 200;
        }

        private static boolean valid(float[] slots) {
            if (slots == null || slots.length != 42) return false;
            for (float f : slots) if (!Float.isFinite(f)) return false;
            return true;
        }
    }

    static int backgroundRadius() {
        return snapshot == null ? BACKGROUND_RADIUS : (int) (BACKGROUND_RADIUS * (snapshot.backgroundPercent / 100f));
    }

    static int glass(int radius) {
        if (snapshot == null) return radius;
        int pct = snapshot.glassPercent;
        return pct == 0 ? 0 : Math.max(1, Math.round(radius * pct / 100f));
    }

    static float[] parameters(View view, boolean light) {
        views.put(view, light);
        return parameters(light);
    }

    private static float[] parameters(boolean light) {
        if (snapshot == null) return DockGlassPreset.parameters(light);
        return (light ? snapshot.light : snapshot.dark).clone();
    }

    private static float adjust(float base, float offset) {
        return base == 0f ? offset : base * (1f + offset / 10f);
    }

    static float[] tune(Bundle b, boolean light) {
        if (b == null) return DockGlassPreset.parameters(light);
        float[] base = b.getBoolean("unify_enabled") ? b.getFloatArray("unified_base_params")
                : DockGlassPreset.parameters(light);
        float[] offsets = b.getFloatArray("slot_offsets");
        float[] out = base.clone();
        long mask = b.getBoolean("material_active") ? b.getLong("slot_mask", 0x1FFFFFC4FFL) : 0;
        for (int i = 0; i < 42; i++) {
            if ((mask & (1L << i)) != 0) out[i] = adjust(base[i], offsets[i]);
        }
        Bundle scene = b.getBundle("scene_brightness");
        if (scene == null) scene = Bundle.EMPTY;
        out[34] = adjust(base[34], scene.getFloat("default", offsets[34]));
        if (light && scene.getBoolean("auto_enabled")) out[34] -= scene.getFloat("auto_darken", .3f);
        return out;
    }

    // Only update material setters. Re-running applyMaterial would thaw a paused capture.
    private static void update(Snapshot next) {
        if (snapshot == null && next == null) return;
        if (snapshot != null && next != null && snapshot.revision == next.revision) return;
        snapshot = next;
        views.forEach((view, light) -> {
            if (!view.isAttachedToWindow() || !(view.getParent() instanceof View backdrop)) return;
            mark(view, backdrop);
            try {
                HiddenApiBypass.invoke(View.class, backdrop, "setMiBackgroundBlurRadius", backgroundRadius());
                HiddenApiBypass.invoke(View.class, backdrop, "setMiGlassBlurRadius",
                        glass(DockGlassPreset.SMALL_BLUR_RADIUS), glass(DockGlassPreset.BIG_BLUR_RADIUS));
                HiddenApiBypass.invoke(View.class, view, "setMiGlass", (Object) parameters(light));
                backdrop.postInvalidateOnAnimation();
                view.postInvalidateOnAnimation();
            } catch (Exception error) {
                ModuleLog.w("HyperCeiler.DockGlass", "SFG refresh failed", error);
            }
        });
    }
}
