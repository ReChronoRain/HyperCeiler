// SPDX-License-Identifier: AGPL-3.0-or-later
// JVM-only registration test with synthetic settings and the repo's OS4 API stubs.
package com.sevtinge.hyperceiler.libhook.rules.weather;

import android.content.AttributionSource;
import android.content.ContentResolver;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.SystemClock;
import android.util.Log;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.BuildConfig;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import java.util.Collections;
import java.util.List;

public class WeatherBridgeTest {
    static final String LEVEL = "prefs_key_weather_device_level";
    static final String ALLOW = "prefs_key_allow_hook";
    static final String HWS = "android.view.IWindowManager$Stub.onTransact";
    static final String HINT = "android.content.ContentProvider$Transport.call";
    static final String ORIGINAL = "v:1,c:3,g:3";
    static final String LOW = "v:1,c:1,g:1";
    static final String MATCHED = "HWS1 transaction matched";
    static final String PARCELS = "HWS1 parcels present";
    static final String FRAME = "HWS1 frame accepted";
    static final String VERIFIED = "HWS1 caller verified";
    static final String WRITTEN = "HWS1 reply written";

    static void register() {
        var bridge = new WeatherNativeBridgeOS4(new WeatherNativeEndpointOS4(
            (uid,pid) -> uid == 10123 && pid == 81));
        bridge.init();
        assert BaseHook.slots.containsKey(HWS);
    }

    static boolean probe(String stage, String name, String key, String expected) {
        var source = new AttributionSource();
        source.name = name;
        var args = new Object[]{source,"settings","GET_system",key,null};
        var original = new Bundle();
        original.putString("value", ORIGINAL);
        var call = new HookParam(args,original);
        var hook = BaseHook.slots.get(HINT);
        if (hook != null) hook.after(call);
        var result = (Bundle)call.getResult();
        assert ORIGINAL.equals(original.getString("value"));
        assert expected == null || expected.equals(result.getString("value"));
        System.out.printf("%s HWS_registered=%b hint_registered=%b copied=%b%n",
            stage,BaseHook.slots.containsKey(HWS),hook!=null,original!=result);
        return LOW.equals(result.getString("value"));
    }

    enum Request { UNRELATED, NO_REPLY, NO_DATA, BAD_DESCRIPTOR, ONEWAY, EXTRA, DENIED, VERIFIED_PENDING }

    static void transaction(Request kind, String... events) {
        int[] checks = {0};
        var endpoint = new WeatherNativeEndpointOS4((uid,pid) -> {
            checks[0]++;
            return kind == Request.VERIFIED_PENDING && uid == 10123 && pid == 81;
        });
        new WeatherNativeBridgeOS4(endpoint).init();
        Log.events.clear();
        var data = new Parcel();
        var reply = new Parcel();
        data.invalid = kind == Request.BAD_DESCRIPTOR;
        data.extra = kind == Request.EXTRA ? 4 : 0;
        int code = WeatherNativeEndpointOS4.TRANSACTION_CODE;
        var args = new Object[]{kind == Request.UNRELATED ? code + 1 : code,
            kind == Request.NO_DATA ? null : data, kind == Request.NO_REPLY ? null : reply,
            kind == Request.ONEWAY ? IBinder.FLAG_ONEWAY : 0};
        var call = new HookParam(args, null);
        long before = SystemClock.now;
        int queries = ContentResolver.queries;
        try {
            SystemClock.now = 0; // Keep the verified case pending without starting an asynchronous worker.
            BaseHook.slots.get(HWS).before(call);
            assert Log.events.equals(BuildConfig.DEBUG ? List.of(events) : List.of()) : kind;
            assert data.dataPosition() == 7;
            assert ContentResolver.queries == queries;
            assert checks[0] == (kind == Request.DENIED || kind == Request.VERIFIED_PENDING ? 1 : 0);
            if (kind == Request.UNRELATED || kind == Request.NO_REPLY) {
                assert call.getResult() == (kind == Request.NO_REPLY ? Boolean.FALSE : null);
                assert reply.bytes.position() == 0;
            } else {
                assert Boolean.TRUE.equals(call.getResult());
                assert reply.bytes.position() == 48;
                reply.bytes.flip();
                for (int i=0; i<12; i++)
                    assert reply.bytes.getInt() == (i == 0 ? 0x48575331 : i == 9 ? 3 : 0);
            }
        } finally {
            SystemClock.now = before;
            BaseHook.clear();
        }
    }

    public static void main(String[] args) {
        assert BuildConfig.DEBUG == Boolean.parseBoolean(args[0]);
        var endpoint = new WeatherNativeEndpointOS4();
        var count = Log.count;
        endpoint.trace("not a fixed message");
        assert count.get() == 0;
        for (int i=0; i<100; i++) endpoint.trace("display hint applied");
        assert count.get()==(BuildConfig.DEBUG ? 16 : 0);
        endpoint.trace("pending");
        endpoint.trace("published");
        endpoint.trace("available");
        assert count.get()==(BuildConfig.DEBUG ? 19 : 0);
        java.util.stream.IntStream.range(0,256).parallel().forEach(i -> {
            endpoint.trace("pending");
            endpoint.trace("published");
            endpoint.trace("available");
            endpoint.trace("route registered");
            endpoint.trace("refresh failed");
            endpoint.trace(MATCHED);
            endpoint.trace(PARCELS);
            endpoint.trace(FRAME);
            endpoint.trace(VERIFIED);
            endpoint.trace(WRITTEN);
        });
        assert count.get()==(BuildConfig.DEBUG ? 80 : 0);
        for (String event : List.of(MATCHED, PARCELS, FRAME, VERIFIED, WRITTEN))
            assert Collections.frequency(Log.events,event)==(BuildConfig.DEBUG ? 4 : 0);
        transaction(Request.UNRELATED);
        transaction(Request.NO_REPLY, MATCHED);
        transaction(Request.NO_DATA, MATCHED, WRITTEN);
        transaction(Request.BAD_DESCRIPTOR, MATCHED, PARCELS, "transaction failed", WRITTEN);
        transaction(Request.ONEWAY, MATCHED, PARCELS, "invalid frame", WRITTEN);
        transaction(Request.EXTRA, MATCHED, PARCELS, "invalid frame", WRITTEN);
        transaction(Request.DENIED, MATCHED, PARCELS, FRAME, "unverified caller", WRITTEN);
        transaction(Request.VERIFIED_PENDING, MATCHED, PARCELS, FRAME, VERIFIED, "pending", WRITTEN);
        System.out.println("PASS Weather transaction stages, neutral replies and trace limits debug=" + args[0]);

        final String name = "com.miui.weather2", key = "deviceLevelList";
        var prefs = PrefsBridge.prefs;
        prefs.put(ALLOW,true);
        prefs.put(LEVEL,"3");
        register();
        probe("initial_default",name,key,ORIGINAL);
        var remote = PrefsBridge.remote;
        remote.changed("unrelated");
        assert android.os.Handler.count()==0;
        prefs.put(LEVEL,"0");
        remote.changed(LEVEL);
        remote.changed(LEVEL);
        assert !BaseHook.slots.containsKey(HINT) && android.os.Handler.count()<=1;
        android.os.Handler.drain();
        boolean enabled = probe("first_low_after_default",name,key,null);
        BaseHook.clear();
        assert remote.callbacks.isEmpty();
        register();
        probe("fresh_bridge_low",name,key,LOW);
        probe("wrong_source","unrelated",key,ORIGINAL);
        probe("wrong_key",name,"unrelated",ORIGINAL);
        prefs.put(ALLOW,false);
        probe("permission_off",name,key,ORIGINAL);
        prefs.put(ALLOW,true);
        prefs.put(LEVEL,"3");
        probe("default_again",name,key,ORIGINAL);
        prefs.put(LEVEL,"0");
        remote.changed(LEVEL);
        android.os.Handler.drain();
        probe("second_low",name,key,LOW);
        BaseHook.clear();
        assert remote.callbacks.isEmpty();
        prefs.put(LEVEL,"3");
        register();
        prefs.put(LEVEL,"0");
        remote.changed(LEVEL);
        BaseHook.clear();
        android.os.Handler.drain();
        assert BaseHook.slots.isEmpty() && remote.callbacks.isEmpty();
        remote.fail=true;
        prefs.put(LEVEL,"3");
        register();
        prefs.put(LEVEL,"0");
        remote.changed(LEVEL);
        android.os.Handler.drain();
        probe("listener_unavailable_initial_default",name,key,ORIGINAL);
        BaseHook.clear();
        register();
        probe("listener_unavailable_start_low",name,key,LOW);
        BaseHook.clear();
        assert remote.callbacks.isEmpty();
        remote.fail=false;
        PrefsBridge.current=null;
        register();
        probe("missing_handle",name,key,ORIGINAL);
        BaseHook.clear();
        PrefsBridge.current=remote;
        if (enabled) checkLifecycle(name,key);
        assert BuildConfig.DEBUG || count.get()==0;
        System.out.println("synthetic_checks=PASS no_stale_install=true no_duplicate=true");
        System.out.println("first_low_without_framework_reload=" + enabled);
        if (!enabled)
            throw new AssertionError("first low selection missing after initial default");
    }

    static void checkLifecycle(String name,String key) {
        var prefs=PrefsBridge.prefs;
        var remote=PrefsBridge.remote;
        prefs.put(LEVEL,"3");
        register();
        assert remote.callbacks.size()==1;
        var stale=remote.callbacks.get(0);
        prefs.put(LEVEL,"0");
        remote.changed(LEVEL);
        prefs.put(LEVEL,"3");
        remote.changed(LEVEL);
        assert android.os.Handler.count()==1;
        android.os.Handler.drain();
        assert !BaseHook.slots.containsKey(HINT);
        prefs.put(LEVEL,"0");
        probe("no_notification",name,key,ORIGINAL);
        PrefsBridge.failRead=true;
        remote.changed(LEVEL);
        android.os.Handler.drain();
        assert !BaseHook.slots.containsKey(HINT);
        PrefsBridge.failRead=false;
        prefs.put(ALLOW,false);
        remote.changed(null);
        android.os.Handler.drain();
        assert !BaseHook.slots.containsKey(HINT);
        prefs.put(ALLOW,true);
        remote.changed(ALLOW);
        android.os.Handler.drain();
        probe("notification_retry",name,key,LOW);
        PrefsBridge.failRead=true;
        probe("failed_read",name,key,ORIGINAL);
        PrefsBridge.failRead=false;
        PrefsBridge.current=null;
        probe("lost_handle",name,key,ORIGINAL);
        PrefsBridge.current=new android.content.SharedPreferences();
        probe("replaced_handle",name,key,ORIGINAL);
        BaseHook.clear();
        assert remote.callbacks.isEmpty();
        stale.onSharedPreferenceChanged(remote,LEVEL);
        assert android.os.Handler.count()==0 && BaseHook.slots.isEmpty();
        PrefsBridge.current=remote;
        prefs.put(LEVEL,"3");
        register();
        stale=remote.callbacks.get(0);
        prefs.put(LEVEL,"0");
        remote.changed(LEVEL);
        assert android.os.Handler.count()==1;
        BaseHook.clear();
        stale.onSharedPreferenceChanged(remote,LEVEL);
        assert android.os.Handler.count()==0 && remote.callbacks.isEmpty();
    }
}
