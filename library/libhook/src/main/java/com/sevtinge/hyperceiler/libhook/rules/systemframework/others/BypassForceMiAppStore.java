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
import android.net.Uri;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.util.List;

import io.github.libxposed.api.XposedInterface;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/**
 * 绕过打开应用商店时强制使用小米应用商店
 *
 * @author LuoYunXi0407
 */
public class BypassForceMiAppStore extends BaseHook {

    private static final String PREF_FORCE_CHOOSER = "system_framework_bypass_force_mi_appstore";
    private static final String PREF_DETAIL_MINI = "system_framework_market_use_detailmini";

    @Override
    public void init() {
        Class<?> service = findClassIfExists("com.android.server.wm.ActivityTaskManagerService");
        if (service == null) return;
        List<XposedInterface.HookHandle> handles = hookAllMethods(service, "startActivity", new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object[] args = param.getArgs();
                for (int i = 0; i < args.length; i++) {
                    if (args[i] instanceof Intent input) {
                        try {
                            Intent result = route(input);
                            if (result != input) args[i] = result;
                        } catch (RuntimeException ignored) {
                            // 输入来自其他应用。异常时保留原请求，不记录可能包含私人内容的地址。
                        }
                        return;
                    }
                }
            }
        });
        if (handles == null || handles.isEmpty()) {
            XposedLog.w(TAG, getPackageName(), "未找到应用商店跳转入口");
        }
    }

    // 普通网页、搜索页和缺少应用标识的地址都不需要读取偏好，也不能改写原协议。
    private static Intent route(Intent input) {
        if (!Intent.ACTION_VIEW.equals(input.getAction())) return input;
        Uri data = input.getData();
        if (data == null) return input;
        boolean xiaomi = "mimarket".equals(data.getScheme());
        if (!xiaomi && !"market".equals(data.getScheme())) return input;
        if (!"details".equals(data.getEncodedAuthority())) return input;
        String path = data.getEncodedPath();
        boolean compact = "/detailmini".equals(path);
        if (!compact && path != null && !path.isEmpty() && !"/".equals(path)) return input;
        String id = data.getQueryParameter("id");
        if (id == null || id.trim().isEmpty()) return input;

        boolean chooser = PrefsBridge.getBoolean(PREF_FORCE_CHOOSER);
        boolean mini = PrefsBridge.getBoolean(PREF_DETAIL_MINI);
        if (!chooser && !mini) return input;

        // 原请求可能由调用方复用。只在副本上调整详情地址，并保留类型、查询参数、显式组件和其他标记。
        Intent target = new Intent(input);
        if (xiaomi || (mini && !compact)) {
            Uri.Builder builder = data.buildUpon();
            if (xiaomi) builder.scheme("market");
            if (mini && !compact) builder.path("/detailmini");
            target.setDataAndType(builder.build(), input.getType());
        }
        target.setPackage(null);
        target.removeFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return chooser ? Intent.createChooser(target, null) : target;
    }
}
