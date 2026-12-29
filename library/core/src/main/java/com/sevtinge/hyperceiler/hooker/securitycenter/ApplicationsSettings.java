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
package com.sevtinge.hyperceiler.hooker.securitycenter;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion;

import android.content.ComponentName;
import android.content.pm.PackageManager;

import androidx.preference.Preference;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;

public class ApplicationsSettings extends DashboardFragment {

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.security_center_app;
    }

    @Override
    public void initPrefs() {
        if (!isMoreHyperOSVersion(4f)) return;
        // 两个入口分别检查目标组件和手机管家权限，避免只支持其中一项时一并隐藏。
        showEntry("prefs_key_security_center_aosp_app_info", "com.android.settings.SubSettings");
        showEntry("prefs_key_security_center_aosp_app_manager",
            "com.android.settings.applications.ManageApplications");
    }

    private void showEntry(String key, String className) {
        Preference entry = findPreference(key);
        if (entry == null) return;
        PackageManager pm = requireContext().getPackageManager();
        try {
            var info = pm.getActivityInfo(new ComponentName("com.android.settings", className), 0);
            entry.setVisible(info.exported && info.enabled && info.applicationInfo.enabled
                && (info.permission == null || pm.checkPermission(info.permission,
                    "com.miui.securitycenter") == PackageManager.PERMISSION_GRANTED));
        } catch (PackageManager.NameNotFoundException | SecurityException ignored) {
            entry.setVisible(false);
        }
    }
}
