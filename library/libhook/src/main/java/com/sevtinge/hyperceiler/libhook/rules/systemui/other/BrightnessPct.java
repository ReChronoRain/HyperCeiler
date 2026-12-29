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
package com.sevtinge.hyperceiler.libhook.rules.systemui.other;

import static com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.mPct;
import static com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.removePct;

import android.annotation.SuppressLint;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class BrightnessPct extends BaseHook {
    @Override
    @SuppressLint("SetTextI18n")
    public void init() {
        hookAllMethods("com.android.systemui.controlcenter.policy.MiuiBrightnessController", "onStop", new IMethodHook() {
            @Override
            public void after(HookParam param) {
                // 音量与亮度共用标签，只清理亮度面板自己创建的提示。
                if (mPct == null || !Integer.valueOf(2).equals(mPct.getTag())) return;
                if (mPct.getParent() != null) removePct(mPct);
                else mPct = null;
            }
        });

        final Class<?> brightnessUtils = findClassIfExists("com.android.systemui.controlcenter.policy.BrightnessUtils");
        hookAllMethods("com.android.systemui.controlcenter.policy.MiuiBrightnessController", "onChanged", new IMethodHook() {
            @Override
            public void after(HookParam param) {
                if (mPct == null || !Integer.valueOf(2).equals(mPct.getTag()) || brightnessUtils == null) return;
                if (param.getArgs().length <= 3 || !(param.getArgs()[3] instanceof Integer current)) return;
                Object maximum = getStaticObjectField(brightnessUtils, "GAMMA_SPACE_MAX");
                if (maximum instanceof Integer max && max > 0 && current >= 0 && current <= max) {
                    mPct.setText((current * 100L / max) + "%");
                }
            }
        });
    }
}
