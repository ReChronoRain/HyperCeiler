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
package com.sevtinge.hyperceiler.hooker.systemui.statusbar;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion;

import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;

import fan.preference.SeekBarPreferenceCompat;

public class NewClockIndicatorLayoutSettings extends DashboardFragment {

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.system_ui_status_bar_new_clock_indicator_1;
    }

    @Override
    public void initPrefs() {
        SwitchPreference avoidIsland = findPreference("prefs_key_system_ui_statusbar_clock_avoid_island");
        if (avoidIsland == null) return;
        if (!isMoreHyperOSVersion(3f)) {
            setPreVisible(avoidIsland, false);
            return;
        }

        // Fixed width takes precedence in StatusBarClockNew. Keep the saved
        // switch value so it takes effect again when the user resets the width.
        SeekBarPreferenceCompat width = findPreference("prefs_key_system_ui_statusbar_clock_fixedcontent_width_1");
        if (width == null) return;
        int automatic = width.getMinValue();
        avoidIsland.setEnabled(width.getCurrentValue() <= automatic);
        width.setOnPreferenceChangeListener((preference, value) -> {
            if (value instanceof Integer size) avoidIsland.setEnabled(size <= automatic);
            return true;
        });
    }
}
