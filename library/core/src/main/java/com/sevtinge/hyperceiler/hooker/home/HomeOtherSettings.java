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
package com.sevtinge.hyperceiler.hooker.home;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;

public class HomeOtherSettings extends DashboardFragment {

    @Override
    public int getPreferenceScreenResId() {
        if (isMoreHyperOSVersion(3f)) {
            return R.xml.home_other_new;
        }
        return R.xml.home_other;
    }

    @Override
    public void initPrefs() {
        int xml = getPreferenceScreenResId();
        boolean pad = isPad();
        // 旧版平板的限制沿用原规则。手机和四代平板不需要逐项查找这些控件。
        if (pad && !isHyperOSVersion(4f)) {
            if (xml == R.xml.home_other_new) {
                setFuncHint(findPreference("prefs_key_home_widget_allow_moved_to_minus_one_screen"), 1);
            }
            setFuncHint(findPreference("prefs_key_home_other_freeform_shortcut_menu"), 2);
            setFuncHint(findPreference("prefs_key_home_other_allow_share_apk"), 1);
            setFuncHint(findPreference("prefs_key_home_title_hide_report_text"), 1);
            setFuncHint(findPreference("prefs_key_home_other_disable_prestart"), 1);
        }
        findPreference("prefs_key_home_other_mi_pad_enable_more_setting").setVisible(pad && xml == R.xml.home_other);
        HomeOS4AdaptationGate.apply(getPreferenceScreen(), xml);
    }

}
