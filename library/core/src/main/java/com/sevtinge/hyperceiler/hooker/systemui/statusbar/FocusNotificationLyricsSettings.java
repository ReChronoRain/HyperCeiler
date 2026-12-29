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
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion;

import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;

public class FocusNotificationLyricsSettings extends DashboardFragment {
    SwitchPreference mHideClock;

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.system_ui_status_bar_music;
    }

    @Override
    public void initPrefs() {
        mHideClock = findPreference("prefs_key_system_ui_statusbar_music_hide_clock");

        if (mHideClock != null && (isPad() || isMoreAndroidVersion(36))) {
            // Unsupported here, but a saved choice may still be used on an older phone.
            // setFuncHint also removes the stored preference on page entry.
            mHideClock.setEnabled(false);
            mHideClock.setSummary(R.string.unsupported_system_func);
        }
    }
}
