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

/**
 * 禁用 HyperOS 4 / Android 17 开发者验证（ADV）的「未验证应用提醒」二次确认弹窗与提示条。
 *
 * 判定链（应用包管理组件 5.5.7.0.0，实测日志 tag FullSafeAppDetailFragment）：
 * 点击「继续安装」后，FullSafeAppDetailFragment.checkAdvCertBeforeInstall 调用
 * 混淆类 l2.h#b(CloudParams)：仅当非应用商店应用、advCertified == false 且 advPopSwitch == true 时
 * 才展示「未验证应用提醒」弹窗（AdvCertWarningDialog）；准备页的「开发者验证提醒」提示条由
 * l2.h#c(CloudParams) 按 advCertified == false 判断。
 *
 * 两个判定最终都只读 com.miui.packageInstaller.model.AdvCertResponse 的 getAdvCertified()/
 * getAdvPopSwitch()。该模型类及 getter 名称未被混淆，且上面两处是其在安装器内的全部调用点，
 * 因此在这里恒定返回 true/false 即可让全部 ADV 提醒失效，流程走「跳过提醒，继续安装」。
 * 相比 hook 混淆类 l2.h，这种写法不随安装器混淆映射变化而失效。
 */
public class DisableDeveloperVerification extends BaseHook {
    private static final String ADV_CERT_RESPONSE = "com.miui.packageInstaller.model.AdvCertResponse";

    @Override
    public void init() {
        Class<?> advCertResponse = findClassIfExists(ADV_CERT_RESPONSE);
        if (advCertResponse == null) return;

        hookBooleanGetter(advCertResponse, "getAdvCertified", true);
        hookBooleanGetter(advCertResponse, "getAdvPopSwitch", false);
    }

    /** 仅在 0 参签名且返回 boolean / Boolean 时挂接，避免不同版本包管理组件误钩导致崩溃。 */
    private void hookBooleanGetter(Class<?> clazz, String methodName, boolean result) {
        Method method = findMethodExactIfExists(clazz, methodName, new Class<?>[0]);
        if (method == null) return;
        Class<?> returnType = method.getReturnType();
        if (returnType != boolean.class && returnType != Boolean.class) return;

        hookMethod(method, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.setResult(Boolean.valueOf(result));
            }
        });
    }
}
