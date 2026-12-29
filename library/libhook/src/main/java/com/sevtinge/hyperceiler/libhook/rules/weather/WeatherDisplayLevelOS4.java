// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.weather;

import android.content.AttributionSource;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Binder;
import android.os.Bundle;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.utils.api.ContextUtils;
import java.util.Map;

/** Per-call display hint for Weather 18.0.1.5-R. Never persist a system setting. */
final class WeatherDisplayLevelOS4 {
    private static final String WEATHER = "com.miui.weather2";
    private static final String LEVEL = "prefs_key_weather_device_level";
    private static final long VERSION = 180001050L;

    private WeatherDisplayLevelOS4() {}

    static int selected(Map<String, ?> prefs) {
        if (prefs == null || !Boolean.TRUE.equals(prefs.get("prefs_key_allow_hook"))) return 3;
        Object framework = prefs.get("prefs_key_framework_api_allow_hook");
        if (framework != null && !Boolean.TRUE.equals(framework)) return 3;
        Object option = prefs.get(LEVEL);
        return "0".equals(option) ? 0 : "1".equals(option) ? 1 : "2".equals(option) ? 2 : 3;
    }

    static Bundle forWeather(Object[] args, Object result, WeatherNativeEndpointOS4 endpoint) {
        if (args == null || args.length != 5 || !"deviceLevelList".equals(args[3])
            || !"GET_system".equals(args[2]) || !"settings".equals(args[1])
            || !(args[0] instanceof AttributionSource source)
            || !(result instanceof Bundle original) || !WEATHER.equals(source.getPackageName())) return null;
        int uid = Binder.getCallingUid();
        int pid = Binder.getCallingPid();
        if (source.getUid() != uid || !endpoint.verifiedWeatherCaller(uid, pid)) return null;
        String value = original.getString("value");
        // Both the version and the single profile format were checked on shennong.
        // Unknown versions, missing grades and multi-profile values must remain untouched.
        if (value == null || !value.matches("v:1,c:[123],g:[123]")) return null;
        Context context = ContextUtils.getContextNoError(ContextUtils.FlAG_ONLY_ANDROID);
        if (context == null) return null;
        try {
            PackageInfo app = context.getPackageManager().getPackageInfo(WEATHER, 0);
            if (app == null || app.getLongVersionCode() != VERSION || app.applicationInfo == null
                || app.applicationInfo.uid != uid) return null;
        } catch (android.content.pm.PackageManager.NameNotFoundException unavailable) {
            return null;
        }
        int level = selected(PrefsBridge.getAll());
        if (level == 3) return null;
        // CPU/GPU grades are 1-based. Keep the independently computed RAM grade.
        String requested = "v:1,c:" + (level + 1) + ",g:" + (level + 1);
        if (value.equals(requested)) return null;
        Bundle copy = new Bundle(original);
        copy.putString("value", requested);
        return copy;
    }
}
