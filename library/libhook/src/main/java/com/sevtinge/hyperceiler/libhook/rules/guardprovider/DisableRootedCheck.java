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

package com.sevtinge.hyperceiler.libhook.rules.guardprovider;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;

/**
 * 禁用环境检查（系统安全组件 / com.miui.guardprovider）。
 * <p>
 * 3.1.4 起旧锚点 {@code "/system/bin/" + boolean 返回值} 命中数为 0：包内仅剩的
 * su / test-keys 检测属于 miuix AutoDensity，与 guardprovider 自身的环境检查无关；
 * guardprovider 真正在用的只剩「是否安装了 root 管理器」这一处，它是返回 boolean
 * 的静态方法，特征字符串 {@code "root manager found: "}（整包唯一）。
 * <p>
 * 需要注意 AutoDensity 那处的检测结果保存在 {@code static final boolean}，
 * 反射写入会抛 {@code IllegalAccessException}，{@code <clinit>} 又不被反射暴露，
 * 因此这里不处理它。
 * <p>
 * 旧世代（3.0.x 及更早）仍是 {@code "/system/bin/"} 加一堆 boolean 检测方法的形态，
 * 该锚点保留为新锚点落空后的回退，两条路径互斥。
 * <p>
 * 改动日志 (2026.12.06)：本 ROM（guardprovider 1.8.5-20231123.1，OS4.0.8）两条锚点都真失配，
 * 离线反汇编复算：{@code "root manager found: "} 0 命中、{@code "/system/bin/"} 0 命中；
 * 该版本是病毒扫描引擎宿主（自有类只有 GuardApplication / GuardProvider / SecurityService /
 * MiEngine 等 23 个），自身没有 root / 环境检查实现。包内唯一的 root 检测来自内置的 Firebase
 * Crashlytics（{@code p1/h.z()Z}，特征串 {@code "/system/app/Superuser.apk"} + {@code "/system/xbin/su"}），
 * 但 {@code p1/*} 只被 Crashlytics 内部类引用、{@code com.miui.guardprovider} 对它的引用为 0，
 * 不属于本功能目标，不新增锚点。改为设计性干净跳过：initDexKit() 固定返回 true，
 * init() 判空后打 W 说明 ROM 已移除并返回，不再出现 {@code Skip hook because initDexKit returned false}。
 * 复算细节见 .tmp/dexlab/pi-DisableRootedCheck.md。
 */
public class DisableRootedCheck extends BaseHook {

    /** 检测 Magisk 等 root 管理器是否已安装的方法（3.1.4 及以后）。 */
    private Method mRootManagerCheckMethod;

    /** 旧世代：su / test-keys 等一组返回 boolean 的检测方法。 */
    private List<Method> mLegacyCheckMethods = Collections.emptyList();

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        // 用 optionalMemberList 而不是 optionalMember：0 命中只落一个空列表并静默缓存，
        // 不会每次进程启动都走一次「Optional DexKit member failed」的异常栈。
        List<Method> rootManagerChecks = optionalMemberList("RootManagerCheck", bridge -> bridge.findMethod(FindMethod.create()
            .matcher(MethodMatcher.create()
                .usingStrings("root manager found: ")
                .returnType(boolean.class)
            )));
        mRootManagerCheckMethod = rootManagerChecks.size() == 1 ? rootManagerChecks.get(0) : null;

        if (mRootManagerCheckMethod == null) {
            // 旧世代回退：su 路径与 Build.TAGS 检测是独立的 boolean 方法。
            mLegacyCheckMethods = optionalMemberList("RootCheckLegacy", bridge -> bridge.findMethod(FindMethod.create()
                .matcher(MethodMatcher.create()
                    .usingStrings("/system/bin/")
                    .returnType(boolean.class)
                )));
        }
        return true;
    }

    @Override
    public void init() {
        if (mRootManagerCheckMethod == null && mLegacyCheckMethods.isEmpty()) {
            XposedLog.w(TAG, getPackageName(), "root check anchors are absent in this ROM; skip");
            return;
        }

        if (mRootManagerCheckMethod != null) {
            XposedLog.d(TAG, getPackageName(), "Hooking root manager check: " + mRootManagerCheckMethod);
            hookMethod(mRootManagerCheckMethod, returnConstant(false));
        }

        for (Method method : mLegacyCheckMethods) {
            XposedLog.d(TAG, getPackageName(), "Hooking legacy root check: " + method);
            hookMethod(method, returnConstant(false));
        }
    }
}
