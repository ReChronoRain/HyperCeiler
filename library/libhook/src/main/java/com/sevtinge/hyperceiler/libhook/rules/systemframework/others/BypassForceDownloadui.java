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
package com.sevtinge.hyperceiler.libhook.rules.systemframework.others;

import android.content.Intent;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.util.List;

import io.github.libxposed.api.XposedInterface;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/**
 * 修复从快速分享查看下载的内容时跳转错误
 *
 * @author LuoYunXi0407
 */
public class BypassForceDownloadui extends BaseHook {

    private static final String ACTION_VIEW_DOWNLOADS = "android.intent.action.VIEW_DOWNLOADS";

    @Override
    public void init() {
        Class<?> controller = findClassIfExists("com.android.server.wm.ActivityStartController");
        if (controller == null) return;
        List<XposedInterface.HookHandle> handles = hookAllMethods(controller, "startActivityInPackage", new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object[] args = param.getArgs();
                for (int i = 0; i < args.length; i++) {
                    if (args[i] instanceof Intent input) {
                        if (!ACTION_VIEW_DOWNLOADS.equals(input.getAction())) return;
                        try {
                            // 只解除下载选择器内部副本的包名限制。原请求及其显式组件仍归调用方所有。
                            Intent target = new Intent(input).setPackage(null);
                            args[i] = Intent.createChooser(target, null);
                        } catch (RuntimeException ignored) {
                            // 无法复制请求时保留原下载入口。
                        }
                        return;
                    }
                }
            }
        });
        if (handles == null || handles.isEmpty()) {
            XposedLog.w(TAG, getPackageName(), "未找到下载选择入口");
        }
    }
}
