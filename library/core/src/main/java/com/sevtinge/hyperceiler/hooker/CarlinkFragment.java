/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.hooker;

import static com.sevtinge.hyperceiler.sub.SubPickerActivity.ALL_APPS_MODE;

import android.content.Intent;

import androidx.preference.Preference;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.sub.SubPickerActivity;

import java.util.Set;

public class CarlinkFragment extends DashboardFragment {
    private static final String PREF_MODE_4_APPS = "prefs_key_carlink_experience_apps_mode_4";
    private static final String PREF_MODE_6_APPS = "prefs_key_carlink_experience_apps";
    private static final String PREF_MODE_7_APPS = "prefs_key_carlink_experience_apps_mode_7";

    private Preference mMode4Apps;
    private Preference mMode6Apps;
    private Preference mMode7Apps;

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.carlink;
    }

    @Override
    public void initPrefs() {
        mMode4Apps = findPreference(PREF_MODE_4_APPS);
        mMode6Apps = findPreference(PREF_MODE_6_APPS);
        mMode7Apps = findPreference(PREF_MODE_7_APPS);
        setupAppPicker(mMode4Apps);
        setupAppPicker(mMode6Apps);
        setupAppPicker(mMode7Apps);
        updateSelectedAppsSummary();
    }

    private void setupAppPicker(Preference preference) {
        if (preference == null) {
            return;
        }
        preference.setOnPreferenceClickListener(selectedPreference -> {
            Intent intent = new Intent(getActivity(), SubPickerActivity.class);
            intent.putExtra("mode", ALL_APPS_MODE);
            intent.putExtra("key", selectedPreference.getKey());
            startActivity(intent);
            return true;
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        updateSelectedAppsSummary();
    }

    private void updateSelectedAppsSummary() {
        updateSelectedAppsSummary(mMode4Apps, PREF_MODE_4_APPS);
        updateSelectedAppsSummary(mMode6Apps, PREF_MODE_6_APPS);
        updateSelectedAppsSummary(mMode7Apps, PREF_MODE_7_APPS);
    }

    private void updateSelectedAppsSummary(Preference preference, String prefKey) {
        if (preference == null) {
            return;
        }
        Set<String> selectedApps = PrefsBridge.getStringSet(prefKey);
        int count = selectedApps == null ? 0 : selectedApps.size();
        preference.setSummary(
            count == 0
                ? getString(R.string.carlink_experience_apps_empty)
                : getString(R.string.carlink_experience_apps_count, count)
        );
    }
}
