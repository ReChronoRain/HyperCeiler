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
package com.sevtinge.hyperceiler.hooker.systemui;

import static com.sevtinge.hyperceiler.sub.SubPickerActivity.ALL_APPS_MODE;

import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;

import androidx.preference.Preference;

import com.sevtinge.hyperceiler.common.log.AndroidLog;
import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.prefs.RecommendPreference;
import com.sevtinge.hyperceiler.sub.SubPickerActivity;

import fan.preference.SeekBarPreferenceCompat;

public class ControlCenterSettings extends DashboardFragment {

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.system_ui_control_center;
    }

    @Override
    public void initPrefs() {
        Preference.OnPreferenceClickListener pickApps = preference -> {
            Intent intent = new Intent(requireActivity(), SubPickerActivity.class);
            intent.putExtra("mode", ALL_APPS_MODE);
            intent.putExtra("key", preference.getKey());
            startActivity(intent);
            return true;
        };
        findPreference("prefs_key_system_ui_control_center_expand_notification")
                .setOnPreferenceClickListener(pickApps);
        findPreference("prefs_key_system_ui_focus_notification_list")
                .setOnPreferenceClickListener(pickApps);

        SeekBarPreferenceCompat columns = findPreference("prefs_key_system_control_center_old_qs_grid_columns");
        if (columns != null) {
            // The seek bar reports zero-based offsets while dragging. The preference
            // supplies the final column count, including its minimum and step, on release.
            columns.setOnPreferenceChangeListener((preference, value) -> {
                if (!(value instanceof Integer count)
                        || count < columns.getMinValue() || count > columns.getMaxValue()) return false;
                if (count == columns.getCurrentValue()) return true;
                try {
                    Settings.Secure.putInt(requireContext().getContentResolver(), "sysui_qqs_count", count);
                } catch (RuntimeException unavailable) {
                    // Keep the module preference usable when the system setting is read-only.
                    AndroidLog.w("ControlCenterSettings", "Cannot update collapsed tile count", unavailable);
                }
                return true;
            });
        }

        Bundle args = new Bundle();
        RecommendPreference recommend = new RecommendPreference(requireContext());
        getPreferenceScreen().addPreference(recommend);
        args.putString(":settings:fragment_args_key", "prefs_key_new_clock_status");
        recommend.addRecommendView(getString(R.string.system_ui_statusbar_clock_title),
                null,
                StatusBarSettings.class,
                args,
                R.string.system_ui_statusbar_title
        );
    }
}
