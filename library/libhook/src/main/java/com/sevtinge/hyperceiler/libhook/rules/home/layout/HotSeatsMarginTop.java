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
package com.sevtinge.hyperceiler.libhook.rules.home.layout;

import android.content.Context;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.appbase.mihome.HomeBaseHookNew;
import com.sevtinge.hyperceiler.libhook.appbase.mihome.Version;
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class HotSeatsMarginTop extends HomeBaseHookNew {

    private void hookMarginTop(String className) {
        Class<?> clazz = findClassIfExists(className);
        if (clazz == null) return;
        if (findMethodExactIfExists(clazz, "calcHotSeatsMarginTop", Context.class, boolean.class) == null) {
            return;
        }
        int marginTopDp = PrefsBridge.getInt("home_layout_hotseats_margin_top", 60);
        findAndHookMethod(clazz, "calcHotSeatsMarginTop", Context.class, boolean.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Context context = (Context) param.getArgs()[0];
                param.setResult(DisplayUtils.dp2px(context, marginTopDp));
            }
        });
    }

    @Version(isPad = false, min = 600000000)
    private void initOS3Hook() {
        hookMarginTop(DEVICE_CONFIG_NEW);
    }

    @Override
    public void initBase() {
        hookMarginTop(DEVICE_CONFIG_OLD);
    }
}