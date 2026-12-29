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

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion;

import android.content.pm.PackageManager;

import androidx.preference.Preference;
import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.utils.ThreadUtils;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.SidebarLineColors;

public class SidebarSettings extends DashboardFragment {

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.security_center_sidebar;
    }

    @Override
    public void initPrefs() {
        SwitchPreference unlockPadSidebar = findPreference("prefs_key_security_center_unlock_pad_sidebar");
        if (unlockPadSidebar != null) {
            unlockPadSidebar.setVisible(isPad());
        }
        if (!isHyperOSVersion(4f)) return;

        // The XML keeps the switch disabled while the external package is checked.
        PackageManager packages = requireContext().getPackageManager();
        var screen = getPreferenceScreen();
        ThreadUtils.postOnBackgroundThread(() -> {
            boolean supported = hasSidebarColors(packages);
            ThreadUtils.postOnMainThread(() -> {
                if (!isAdded() || getPreferenceScreen() != screen) return;
                String base = "prefs_key_security_center_sidebar_line_color";
                for (String suffix : new String[]{"", "_default", "_dark", "_light"}) {
                    Preference item = findPreference(base + suffix);
                    if (item == null) continue;
                    item.setVisible(supported);
                    if (suffix.isEmpty()) item.setEnabled(supported);
                }
            });
        });
    }

    private static boolean hasSidebarColors(PackageManager packages) {
        try {
            return SidebarLineColors.supported(packages.getResourcesForApplication(SidebarLineColors.PACKAGE));
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return false;
        }
    }
}
