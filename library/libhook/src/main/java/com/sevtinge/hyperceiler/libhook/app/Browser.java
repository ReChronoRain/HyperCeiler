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
import com.sevtinge.hyperceiler.libhook.rules.browser.DebugMode;
import com.sevtinge.hyperceiler.libhook.rules.browser.DisableReadFiles;
import com.sevtinge.hyperceiler.libhook.rules.browser.EnableDebugEnvironment;

@HookBase(targetPackage = "com.android.browser")
public class Browser extends BaseLoad {
    @Override
    public void onPackageLoaded() {
        // 非 DexKit 规则
        initHook(new DisableReadFiles(), PrefsBridge.getBoolean("browser_disable_blacklist"));

        // DexKit 规则（集中入队，统一并行解析）
        initHook(new DebugMode(), PrefsBridge.getBoolean("browser_debug_mode"));
        initHook(new EnableDebugEnvironment(), PrefsBridge.getBoolean("browser_enable_debug_environment"));
    }
}
