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
package com.sevtinge.hyperceiler.libhook.rules.systemframework.others;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import java.lang.reflect.Method;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class DisableVerifyCanBeDisabled extends BaseHook {
    private static final String MIUI_PMS_IMPL = "com.android.server.pm.PackageManagerServiceImpl";
    private static final String AOSP_PROTECTED_PACKAGES = "com.android.server.pm.ProtectedPackages";

    @Override
    public void init() {
        if (hookMiuiCanBeDisabled()) return;
        hookAospProtectedPackageCheck();
    }

    /**
     * 旧路径：MIUI 在 system_ext/framework/miui-services.jar 的 PackageManagerServiceImpl 里
     * 提供 canBeDisabled，旧 ROM 上 Hook 它即可放开“受保护应用不可禁用”。
     * 方法仍在时优先走它，保持与旧版本完全一致的窄行为。
     */
    private boolean hookMiuiCanBeDisabled() {
        Class<?> pkg = findClassIfExists(MIUI_PMS_IMPL);
        if (pkg == null) {
            XposedLog.w(TAG, getPackageName(), "find class E " + MIUI_PMS_IMPL);
            return false;
        }
        Method[] methods = pkg.getDeclaredMethods();
        Method voidMethod = null;
        Method booleanMethod = null;
        for (Method method : methods) {
            if ("canBeDisabled".equals(method.getName())) {
                if (method.getReturnType().equals(void.class)) {
                    voidMethod = method;
                    break;
                } else if (method.getReturnType().equals(boolean.class)) {
                    booleanMethod = method;
                    break;
                }
            }
        }
        if (voidMethod == null && booleanMethod == null) {
            // 改动日志 (2026.12.06)：
            // HyperOS 4.0.8（SDK 37）的 miui-services.jar 里 PackageManagerServiceImpl 共 162 个方法，
            // 已完全没有 canBeDisabled（逐方法名单核对，也不存在别的返回 boolean 的 disable 判定入口）；
            // 旧代码在这里只打一条 "method is null" 就返回，开关于是静默失效。
            XposedLog.w(TAG, getPackageName(),
                "canBeDisabled not found in " + MIUI_PMS_IMPL + "; fallback to ProtectedPackages");
            return false;
        }
        if (voidMethod != null) {
            hookMethod(voidMethod,
                new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        param.setResult(null);
                    }
                }
            );
        } else {
            hookMethod(booleanMethod,
                new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        param.setResult(true);
                    }
                }
            );
        }
        return true;
    }

    /**
     * 改动日志 (2026.12.06)：
     * OS4.0.8 把“受保护应用不可禁用”的判定换回 AOSP 路径：
     * PackageManagerService#setEnabledSettings 内联调用
     * ProtectedPackages#isPackageStateProtected(int userId, String packageName)Z，
     * 命中即抛 SecurityException("Cannot disable a protected package: ...")。
     * 在 services.jar 上离线核对：该方法 5 个调用点分别是禁用途经（setEnabledSettings）、
     * 挂起（SuspendPackageHelper#canSuspendPackageForUser）、安装替换（InstallPackageHelper）、
     * 以及 PackageManagerInternalBase / IPackageManagerImpl 两个对外查询口，因此把它置 false
     * 既让设置页的“禁用”可用，也让服务端校验放行。
     * 影响面说明：这同时会放开“受保护应用不可卸载/不可挂起”的系统校验，比旧版 MIUI
     * canBeDisabled（只影响 canBeDisabled 查询）更宽；这是 OS4.0.8 上恢复该功能的唯一可行锚点，
     * 已在 PR 说明里标注，需要在真机上确认设备管理员/配置所有者应用的行为。
     */
    private void hookAospProtectedPackageCheck() {
        Class<?> protectedPackages = findClassIfExists(AOSP_PROTECTED_PACKAGES);
        if (protectedPackages == null) {
            XposedLog.w(TAG, getPackageName(), "find class E " + AOSP_PROTECTED_PACKAGES);
            return;
        }
        Method isPackageStateProtected = null;
        for (Method method : protectedPackages.getDeclaredMethods()) {
            if (!"isPackageStateProtected".equals(method.getName())) continue;
            if (method.getParameterCount() != 2) continue;
            Class<?>[] types = method.getParameterTypes();
            if (types[0].equals(int.class) && types[1].equals(String.class)) {
                isPackageStateProtected = method;
                break;
            }
        }
        if (isPackageStateProtected == null) {
            XposedLog.w(TAG, getPackageName(),
                "ProtectedPackages#isPackageStateProtected(int, String) not found");
            return;
        }
        hookMethod(isPackageStateProtected,
            new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    param.setResult(false);
                }
            }
        );
        XposedLog.i(TAG, getPackageName(),
            "hook ProtectedPackages#isPackageStateProtected (OS4.0.8 path)");
    }
}
