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
package com.sevtinge.hyperceiler.libhook.app;

import com.hchen.database.HookBase;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseLoad;
import com.sevtinge.hyperceiler.libhook.rules.mishare.AddAlwaysOption;
import com.sevtinge.hyperceiler.libhook.rules.mishare.AddAlwaysOptionUi;
import com.sevtinge.hyperceiler.libhook.rules.mishare.MiShareAlwaysOptionCleanup;
import com.sevtinge.hyperceiler.libhook.rules.mishare.NoAutoTurnOff;
import com.sevtinge.hyperceiler.libhook.rules.mishare.OpenLinksInDefaultBrowser;

@HookBase(targetPackage = "com.miui.mishare.connectivity")
public class MiShare extends BaseLoad {

    @Override
    public void onPackageLoaded() {
        initHook(OpenLinksInDefaultBrowser.INSTANCE, PrefsBridge.getBoolean("mishare_use_default_browser"));
        initHook(NoAutoTurnOff.INSTANCE, PrefsBridge.getBoolean("disable_mishare_auto_off")); // 禁用 10 分钟自动关闭
        initHook(MiShareAlwaysOptionCleanup.INSTANCE, true);
        boolean addAlwaysOption = PrefsBridge.getBoolean("mishare_add_always_option");
        initHook(AddAlwaysOption.INSTANCE, addAlwaysOption);
        initHook(AddAlwaysOptionUi.INSTANCE, addAlwaysOption);
    }
}
