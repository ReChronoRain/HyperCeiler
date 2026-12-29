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
package com.sevtinge.hyperceiler.hooker.systemui.statusbar;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad;

import androidx.preference.PreferenceCategory;
import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.common.utils.Os4FeatureStatus;
import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.prefs.XmlPreference;

public class NewClockIndicatorSettings extends DashboardFragment {

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.system_ui_status_bar_new_clock_indicator;
    }

    @Override
    public void initPrefs() {
        PreferenceCategory padClock = findPreference("prefs_key_system_ui_statusbar_clock_pad_show");
        if (!isPad()) {
            // 在手机上保留只读分组，便于查看不适用的日期时钟选项。
            String key = "prefs_key_system_ui_statusbar_clock_pad_hide";
            boolean readOnly = Os4FeatureStatus.isUnavailable(key);
            padClock.setVisible(readOnly);
            if (readOnly) {
                // 布局入口只负责跳转。保留它才能查看下一级五个已禁用的日期时钟设置。
                for (int i = 0; i < padClock.getPreferenceCount(); i++) {
                    if (padClock.getPreference(i) instanceof XmlPreference link
                        && link.getInflatedXml() == R.xml.system_ui_status_bar_new_clock_indicator_4) {
                        link.setDependency(null);
                        link.setTitle(Os4FeatureStatus.label(key, link.getTitle()));
                    }
                }
            }
            return;
        }

        SwitchPreference enabled = findPreference("prefs_key_system_ui_statusbar_clock_all_status_enable");
        padClock.setVisible(enabled.isChecked());
        enabled.setOnPreferenceChangeListener((preference, value) -> {
            padClock.setVisible(Boolean.TRUE.equals(value));
            return true;
        });
    }
}
