/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.libhook.rules.weather;

import android.content.AttributionSource;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcel;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** Independent WMS route: does not depend on Home Dock or Weather feature switches. */
public final class WeatherNativeBridgeOS4 extends BaseHook {
    private final WeatherNativeEndpointOS4 endpoint;
    public WeatherNativeBridgeOS4() { this(new WeatherNativeEndpointOS4()); }
    WeatherNativeBridgeOS4(WeatherNativeEndpointOS4 endpoint) { this.endpoint = endpoint; }
    @Override public void init() {
        var route = findAndHookMethod("android.view.IWindowManager$Stub", "onTransact",
            int.class, Parcel.class, Parcel.class, int.class, new IMethodHook() {
                @Override public void before(HookParam param) {
                    if ((int) param.getArgs()[0] != WeatherNativeEndpointOS4.TRANSACTION_CODE) return;
                    endpoint.trace("HWS1 transaction matched");
                    Parcel data = (Parcel) param.getArgs()[1];
                    Parcel reply = (Parcel) param.getArgs()[2];
                    if (reply == null) { param.setResult(false); return; }
                    if (data == null) {
                        WeatherNativeEndpointOS4.writeReply(reply, null);
                        endpoint.trace("HWS1 reply written");
                        param.setResult(true);
                        return;
                    }
                    endpoint.trace("HWS1 parcels present");
                    int position = data.dataPosition();
                    WeatherNativeEndpointOS4.Snapshot result = null;
                    try { result = endpoint.receive(data, (int) param.getArgs()[3]); }
                    catch (RuntimeException unavailable) { endpoint.trace("transaction failed"); }
                    finally { data.setDataPosition(position); }
                    WeatherNativeEndpointOS4.writeReply(reply, result);
                    endpoint.trace("HWS1 reply written");
                    param.setResult(true);
                }
            });
        registerHotReloadCleanup(endpoint::retire);
        endpoint.activate();
        endpoint.trace(route == null ? "route unavailable" : "route registered");
        // Remote listeners can run while the framework holds its listener lock.
        // Post only a recheck. Never install a hook or read settings in that callback.
        try {
            var prefs = PrefsBridge.getSharedPreferences();
            if (prefs == null) return;
            registerHotReloadCleanup(this::closeDisplayObserver);
            installDisplayIfSelected(prefs);
            if (displayInstalled) return;
            var main = new Handler(Looper.getMainLooper());
            Runnable refresh = () -> installDisplayIfSelected(prefs);
            SharedPreferences.OnSharedPreferenceChangeListener listener = (source, key) -> {
                if (key != null && !key.equals("prefs_key_weather_device_level")
                    && !key.equals("prefs_key_allow_hook")
                    && !key.equals("prefs_key_framework_api_allow_hook")) return;
                synchronized (refresh) {
                    if (displayClosed || displayInstalled) return;
                    main.removeCallbacks(refresh);
                    main.post(refresh);
                }
            };
            prefs.registerOnSharedPreferenceChangeListener(listener);
            endpoint.trace("display observer ready");
            registerHotReloadCleanup(() -> {
                closeDisplayObserver();
                try { prefs.unregisterOnSharedPreferenceChangeListener(listener); }
                catch (RuntimeException | LinkageError unavailable) {
                    debugCallbackError("Weather display observer cleanup failed", unavailable);
                }
                finally { synchronized (refresh) { main.removeCallbacks(refresh); } }
            });
            installDisplayIfSelected(prefs); // Cover a change while attaching the listener.
        } catch (RuntimeException | LinkageError unavailable) {
            debugCallbackError("Weather display observer unavailable", unavailable);
        }
    }

    private volatile boolean displayClosed;
    private volatile boolean displayInstalled;

    private synchronized void closeDisplayObserver() { displayClosed = true; }

    private synchronized void installDisplayIfSelected(SharedPreferences prefs) {
        if (displayClosed || displayInstalled) return;
        try {
            if (prefs != PrefsBridge.getSharedPreferences()
                || WeatherDisplayLevelOS4.selected(PrefsBridge.getAll()) == 3) return;
            var handle = findAndHookMethod("android.content.ContentProvider$Transport", "call",
                AttributionSource.class, String.class, String.class, String.class, Bundle.class,
                new IMethodHook() {
                    @Override public void after(HookParam param) {
                        if (param.getHasThrowable() || param.isSkipped()) return;
                        try {
                            Bundle copy = WeatherDisplayLevelOS4.forWeather(param.getArgs(), param.getResult(), endpoint);
                            if (copy != null && !displayClosed && prefs == PrefsBridge.getSharedPreferences()) {
                                param.setResult(copy);
                                endpoint.trace("display hint applied");
                            }
                        } catch (RuntimeException | LinkageError unavailable) {
                            debugCallbackError("Weather display hint unavailable", unavailable);
                        }
                    }
                });
            displayInstalled = handle != null;
            endpoint.trace(displayInstalled ? "display route registered" : "display route unavailable");
        } catch (RuntimeException | LinkageError unavailable) {
            debugCallbackError("Weather display hint not installed", unavailable);
        }
    }
}
