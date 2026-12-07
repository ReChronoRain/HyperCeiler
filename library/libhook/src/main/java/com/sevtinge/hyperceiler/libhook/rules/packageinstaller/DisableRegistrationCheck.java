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
package com.sevtinge.hyperceiler.libhook.rules.packageinstaller;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Method;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** 禁用小米应用包管理组件中的 ICP / 未备案应用拦截提示。 */
public class DisableRegistrationCheck extends BaseHook {
    @Override
    public void init() {
        Class<?> cloudParams = findClassIfExists("com.miui.packageInstaller.model.CloudParams");
        if (cloudParams == null) return;

        IMethodHook returnFalse = new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.setResult(false);
            }
        };
        hookAllMethods(cloudParams, "isUnrecorded", returnFalse);
        hookAllMethods(cloudParams, "isNewUnregistered", returnFalse);

        // 仅在精确匹配 0 参签名与返回类型时挂接混淆方法，避免不同版本包管理组件误钩导致崩溃。
        Class<?> prepare = findClassIfExists("com.miui.packageInstaller.NewInstallerPrepareActivity");
        if (prepare == null) return;

        Method gateMethod = findMethodExactIfExists(prepare, "r1", new Class<?>[0]);
        if (gateMethod != null && gateMethod.getReturnType() == boolean.class) {
            hookMethod(gateMethod, returnFalse);
        }

        Method callerMethod = findMethodExactIfExists(prepare, "Y0", new Class<?>[0]);
        Method postCheckMethod = findMethodExactIfExists(prepare, "B1", new Class<?>[0]);
        if (callerMethod != null && callerMethod.getReturnType() == void.class
            && postCheckMethod != null && postCheckMethod.getReturnType() == void.class) {
            hookMethod(callerMethod, new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    try {
                        callMethod(param.getThisObject(), "B1");
                        param.setResult(null);
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
    }
}
