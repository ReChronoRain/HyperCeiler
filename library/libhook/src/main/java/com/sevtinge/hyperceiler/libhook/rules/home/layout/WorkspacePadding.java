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

import java.lang.reflect.Method;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class WorkspacePadding extends HomeBaseHookNew {

    Context mContext;
    Class<?> mDeviceConfig;

    @Version(isPad = false, min = 600000000)
    private void initOS3Hook() {
        // OS3 手机桌面由 LayoutRules.kt 通过 PhoneDeviceRules 接管工作区边距，无需再 hook 旧版 DeviceConfig.Init
    }

    @Override
    public void initBase() {
        mDeviceConfig = findClassIfExists(appVersion() >= 600000000 ? DEVICE_CONFIG_NEW : DEVICE_CONFIG_OLD);
        if (mDeviceConfig == null) return;

        Method initMethod = findMethodExactIfExists(mDeviceConfig, "Init", Context.class, boolean.class);
        if (initMethod != null) {
            findAndHookMethod(mDeviceConfig, "Init", Context.class, boolean.class, new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    mContext = (Context) param.getArgs()[0];
                }
            });
        }

        if (PrefsBridge.getBoolean("home_layout_workspace_padding_bottom_enable")) {
            int bottomDp = PrefsBridge.getInt("home_layout_workspace_padding_bottom", 0);
            if (findMethodExactIfExists(mDeviceConfig, "getWorkspaceCellPaddingBottom") != null) {
                findAndHookMethod(mDeviceConfig, "getWorkspaceCellPaddingBottom", new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        param.setResult(mContext != null ? DisplayUtils.dp2px(mContext, bottomDp) : DisplayUtils.dp2px(bottomDp));
                    }
                });
            }
        }

        if (PrefsBridge.getBoolean("home_layout_workspace_padding_top_enable")) {
            int topDp = PrefsBridge.getInt("home_layout_workspace_padding_top", 0);
            if (findMethodExactIfExists(mDeviceConfig, "getWorkspaceCellPaddingTop", Context.class) != null) {
                findAndHookMethod(mDeviceConfig, "getWorkspaceCellPaddingTop", Context.class, new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        param.setResult(DisplayUtils.dp2px(topDp));
                    }
                });
            } else if (findMethodExactIfExists(mDeviceConfig, "getWorkspaceCellPaddingTop") != null) {
                findAndHookMethod(mDeviceConfig, "getWorkspaceCellPaddingTop", new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        param.setResult(DisplayUtils.dp2px(topDp));
                    }
                });
            }
        }

        if (PrefsBridge.getBoolean("home_layout_workspace_padding_horizontal_enable")) {
            int sideDp = PrefsBridge.getInt("home_layout_workspace_padding_horizontal", 0);
            if (findMethodExactIfExists(mDeviceConfig, "getWorkspaceCellPaddingSide") != null) {
                findAndHookMethod(mDeviceConfig, "getWorkspaceCellPaddingSide", new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        param.setResult(DisplayUtils.dp2px(sideDp));
                    }
                });
            }
        }
    }
}