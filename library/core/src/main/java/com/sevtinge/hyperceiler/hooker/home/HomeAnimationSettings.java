/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package com.sevtinge.hyperceiler.hooker.home;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion;

import com.sevtinge.hyperceiler.common.utils.PrefsDataStore;
import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.libhook.provider.HomeLayoutPrefsSnapshot;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;

/** HyperOS 4 launcher animation controls, applied through the launcher's native ratio hook. */
public class HomeAnimationSettings extends DashboardFragment {
    @Override
    public int getPreferenceScreenResId() {
        return R.xml.home_animation;
    }

    @Override
    public void setPreferencesFromResource(int resId, String rootKey) {
        var manager = getPreferenceManager();
        var store = manager.getPreferenceDataStore();
        if (resId != R.xml.home_animation || !isHyperOSVersion(4f)
                || store == null || store.getClass() != PrefsDataStore.class) {
            super.setPreferencesFromResource(resId, rootKey);
            return;
        }

        // 初始化开关时系统会用相反的默认值再查一次。两次均返回相同的有效值，避免写入缺省开关。
        int inherited = inheritedRate();
        manager.setPreferenceDataStore(new PrefsDataStore() {
            @Override
            public boolean getBoolean(String key, boolean fallback) {
                return super.getBoolean(key,
                    HomeLayoutPrefsSnapshot.OPEN_ENABLE_PREF.equals(key) ? inherited != 100 : fallback);
            }

            @Override
            public int getInt(String key, int fallback) {
                return super.getInt(key,
                    HomeLayoutPrefsSnapshot.OPEN_RATE_PREF.equals(key) ? inherited : fallback);
            }
        });
        try {
            super.setPreferencesFromResource(resId, rootKey);
        } finally {
            manager.setPreferenceDataStore(store);
        }
    }

    private int inheritedRate() {
        try {
            var prefs = getSharedPreferences();
            return prefs == null ? 100 : HomeLayoutPrefsSnapshot.legacyOpenRate(
                prefs.getInt("prefs_key_" + HomeLayoutPrefsSnapshot.LEGACY_OPEN_KEY, 100));
        } catch (ClassCastException invalid) {
            return 100;
        }
    }
}
