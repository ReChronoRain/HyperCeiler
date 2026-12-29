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
package com.sevtinge.hyperceiler.hooker;

import android.content.SharedPreferences;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.prefs.LayoutPreference;

public class WeatherFragment extends DashboardFragment {
    private static final String VERSION_CODE = "prefs_key_framework_check_version_code";
    private static final String API_VERSION = "prefs_key_framework_check_api_version";
    private SharedPreferences frameworkPrefs;
    private LayoutPreference warning;
    private boolean runtime;
    private final SharedPreferences.OnSharedPreferenceChangeListener frameworkListener =
        (prefs, key) -> {
            if (key == null || VERSION_CODE.equals(key) || API_VERSION.equals(key)) {
                updateWarning(prefs);
            }
        };

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.weather;
    }

    @Override
    public void initPrefs() {
        runtime = HomeFragment.isHyperOsPackage(requireContext(), "com.miui.weather2");
        LayoutPreference tip = findPreference("prefs_key_home_is_rust");
        if (tip != null) tip.setVisible(runtime);
        warning = findPreference("prefs_key_home_is_rust_no_support");
        updateWarning(getSharedPreferences());
    }

    private void updateWarning(SharedPreferences prefs) {
        if (warning == null) return;
        int api = prefs == null ? -1 : prefs.getInt(API_VERSION, -1);
        long code = prefs == null ? -1 : prefs.getLong(VERSION_CODE, -1);
        warning.setVisible(HomeFragment.shouldWarnRuntimeUnsupported(runtime, api, code));
    }

    @Override
    public void onResume() {
        super.onResume();
        frameworkPrefs = getSharedPreferences();
        if (frameworkPrefs != null) frameworkPrefs.registerOnSharedPreferenceChangeListener(frameworkListener);
        updateWarning(frameworkPrefs);
    }

    @Override
    public void onPause() {
        if (frameworkPrefs != null) {
            frameworkPrefs.unregisterOnSharedPreferenceChangeListener(frameworkListener);
            frameworkPrefs = null;
        }
        super.onPause();
    }
}
