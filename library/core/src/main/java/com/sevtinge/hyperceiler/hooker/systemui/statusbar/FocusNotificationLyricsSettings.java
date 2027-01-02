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
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion;

import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;

public class FocusNotificationLyricsSettings extends DashboardFragment {
    @Override
    public int getPreferenceScreenResId() {
        return R.xml.system_ui_status_bar_music;
    }

    @Override
    public void initPrefs() {
        boolean tablet = isPad();
        if (!tablet && !isMoreAndroidVersion(36)) return;

        SwitchPreference hideClock = findPreference("prefs_key_system_ui_statusbar_music_hide_clock");
        if (!tablet && isHyperOSVersion(4f)) {
            // OS4 手机没有注册时钟切换接收器。子项随父项隐藏，旧配置仍可能单独为开启。
            SwitchPreference clickClock = findPreference("prefs_key_system_ui_statusbar_music_click_clock");
            if (clickClock != null && clickClock.isChecked()) clickClock.setChecked(false);
            if (hideClock != null && hideClock.isChecked()) hideClock.setChecked(false);
        } else {
            if (hideClock != null) setFuncHint(hideClock, 1);
            return;
        }
        if (hideClock != null) {
            hideClock.setEnabled(false);
            hideClock.setSummary(R.string.unsupported_system_func);
        }
    }
}
