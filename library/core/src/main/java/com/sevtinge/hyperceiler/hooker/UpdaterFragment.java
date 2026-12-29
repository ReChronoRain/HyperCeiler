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

import androidx.preference.EditTextPreference;
import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;

import fan.preference.DropDownPreference;

public class UpdaterFragment extends DashboardFragment {
    private EditTextPreference mBigVersion;
    private EditTextPreference mXmsVersion;

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.updater;
    }

    @Override
    public void initPrefs() {
        SwitchPreference enabled = findPreference("prefs_key_updater_enable_miui_version");
        DropDownPreference mode = findPreference("prefs_key_updater_version_mode");
        mBigVersion = findPreference("prefs_key_various_updater_big_version");
        mXmsVersion = findPreference("prefs_key_various_updater_xms_version");

        // The default dependency can make a row visible again when the switch
        // changes. These two rows also depend on the selected version type.
        mBigVersion.setDependency(null);
        mXmsVersion.setDependency(null);
        updateVersionFields(enabled.isChecked(), mode.getValue());
        enabled.setOnPreferenceChangeListener((preference, value) -> {
            updateVersionFields(Boolean.TRUE.equals(value), mode.getValue());
            return true;
        });
        mode.setOnPreferenceChangeListener((preference, value) -> {
            if (!"1".equals(value) && !"2".equals(value)) return false;
            updateVersionFields(enabled.isChecked(), (String) value);
            return true;
        });
    }

    private void updateVersionFields(boolean enabled, String mode) {
        boolean show = enabled && "2".equals(mode);
        mBigVersion.setVisible(show);
        mXmsVersion.setVisible(show);
    }
}
