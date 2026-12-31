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

/** 按设备和手机管家资源决定侧边栏设置的可见性。 */
public class SidebarSettings extends DashboardFragment {

    /** 返回侧边栏设置的布局资源。 */
    @Override
    public int getPreferenceScreenResId() {
        return R.xml.security_center_sidebar;
    }

    /** 初始化平板入口，并在四代系统上异步检查提示线颜色。 */
    @Override
    public void initPrefs() {
        SwitchPreference unlockPadSidebar = findPreference("prefs_key_security_center_unlock_pad_sidebar");
        if (unlockPadSidebar != null) {
            unlockPadSidebar.setVisible(isPad());
        }
        if (!isHyperOSVersion(4f)) return;

        // 在后台检查手机管家资源。页面销毁或更换时丢弃旧结果。
        PackageManager packages = requireContext().getPackageManager();
        var screen = getPreferenceScreen();
        ThreadUtils.postOnBackgroundThread(() -> {
            boolean supported = hasSidebarColors(packages);
            ThreadUtils.postOnMainThread(() -> {
                if (!isAdded() || getPreferenceScreen() != screen) return;
                applySidebarColors(supported);
            });
        });
    }

    private void applySidebarColors(boolean supported) {
        String base = "prefs_key_security_center_sidebar_line_color";
        for (String suffix : new String[]{"", "_default", "_dark", "_light"}) {
            Preference item = findPreference(base + suffix);
            if (item == null) continue;
            item.setVisible(supported);
            if (suffix.isEmpty()) item.setEnabled(supported);
        }
    }

    private static boolean hasSidebarColors(PackageManager packages) {
        try {
            return SidebarLineColors.supported(packages.getResourcesForApplication(SidebarLineColors.PACKAGE));
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return false;
        }
    }
}
