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
import com.sevtinge.hyperceiler.libhook.rules.weather.SetCardLightDarkMode;
import com.sevtinge.hyperceiler.libhook.rules.weather.SetDeviceLevel;
import com.sevtinge.hyperceiler.libhook.rules.weather.UnlockSuperBlur;

@HookBase(targetPackage = "com.miui.weather2")
public class Weather extends BaseLoad {
    @Override
    public void onPackageLoaded() {
        // 非 DexKit 规则
        initHook(new SetDeviceLevel(), PrefsBridge.getStringAsInt("weather_device_level", 3) != 3);

        // DexKit 规则（集中入队，统一并行解析）
        initHook(new SetCardLightDarkMode(), PrefsBridge.getStringAsInt("weather_card_display_type", 0) != 0);
        initHook(UnlockSuperBlur.INSTANCE, PrefsBridge.getBoolean("weather_unlock_blur"));
    }
}
