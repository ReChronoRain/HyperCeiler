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
package com.sevtinge.hyperceiler.libhook.rules.systemframework.volume;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class VolumeMediaSteps extends BaseHook {
    @Override
    public void init() {
        findAndHookMethod("android.os.SystemProperties", "getInt", String.class, int.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                if ("ro.config.media_vol_steps".equals(param.getArgs()[0])) {
                    int steps = PrefsBridge.getInt("system_framework_volume_media_steps", 15);
                    if (steps > 15) {
                        param.setResult(steps);
                    }
                }
            }
        });
    }
}
