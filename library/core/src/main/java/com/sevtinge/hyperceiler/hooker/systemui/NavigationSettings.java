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

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion;

import androidx.preference.Preference;
import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool;

public class NavigationSettings extends DashboardFragment {
    SwitchPreference navigation;

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.system_ui_navigation;
    }

    @Override
    public void initPrefs() {
        if (isHyperOSVersion(4f)) {
            for (String suffix : new String[]{"height", "width", "width_land"}) {
                Preference slider = findPreference("prefs_key_system_ui_navigation_handle_custom_" + suffix);
                if (slider != null) slider.setEnabled(true);
            }
        }
        navigation = findPreference("prefs_key_system_ui_hide_navigation_bar");
        navigation.setOnPreferenceChangeListener((preference, o) -> {
            AppsTool.killApps("com.miui.home", "com.android.systemui");
            return true;
        });
    }
}
