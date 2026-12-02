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
    private static final String PREF_SELECTED_APPS = "prefs_key_carlink_experience_apps";

    private Preference mSelectedApps;

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.carlink;
    }

    @Override
    public void initPrefs() {
        mSelectedApps = findPreference(PREF_SELECTED_APPS);
        if (mSelectedApps == null) {
            return;
        }

        mSelectedApps.setOnPreferenceClickListener(preference -> {
            Intent intent = new Intent(getActivity(), SubPickerActivity.class);
            intent.putExtra("mode", ALL_APPS_MODE);
            intent.putExtra("key", preference.getKey());
            startActivity(intent);
            return true;
        });
        updateSelectedAppsSummary();
    }

    @Override
    public void onResume() {
        super.onResume();
        updateSelectedAppsSummary();
    }

    private void updateSelectedAppsSummary() {
        if (mSelectedApps == null) {
            return;
        }
        Set<String> selectedApps = PrefsBridge.getStringSet(PREF_SELECTED_APPS);
        int count = selectedApps == null ? 0 : selectedApps.size();
        mSelectedApps.setSummary(
            count == 0
                ? getString(R.string.carlink_experience_apps_empty)
                : getString(R.string.carlink_experience_apps_count, count)
        );
    }
}
