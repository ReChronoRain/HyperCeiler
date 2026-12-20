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
package com.sevtinge.hyperceiler.libhook.rules.systemui.navigation;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

/**
 * Hides the drawn gesture line without touching gesture behaviour.
 *
 * <p>The launcher side of "hide gesture line" (HideNavigationBar) works on
 * NavStubView#mHideGestureLine, which feeds gesture hot space sizing and breaks
 * swipe navigation and Circle to Search. On HyperOS 4 the Home APK is also not
 * Dex-based.
 *
 * <p>The line itself is drawn by SystemUI's NavigationHandle from
 * color/navigation_bar_home_handle_{light,dark}_color (via DualTone{Light,Dark}Theme
 * homeHandleColor). Replacing only the colours with transparent hides the line
 * while keeping dimen/navigation_handle_radius and every touch region unchanged.
 */
public class HideGestureLine extends BaseHook {
    private static final int TRANSPARENT = 0;

    @Override
    public void init() {
        setObjectReplacement("com.android.systemui", "color",
            "navigation_bar_home_handle_dark_color", TRANSPARENT);
        setObjectReplacement("com.android.systemui", "color",
            "navigation_bar_home_handle_light_color", TRANSPARENT);
    }
}
