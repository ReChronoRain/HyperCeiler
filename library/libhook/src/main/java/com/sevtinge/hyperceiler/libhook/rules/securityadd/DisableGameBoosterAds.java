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
package com.sevtinge.hyperceiler.libhook.rules.securityadd;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import org.json.JSONObject;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

import java.lang.reflect.Method;

import io.github.libxposed.api.XposedInterface;

public class DisableGameBoosterAds extends BaseHook {
    private static final String REGION_KEY = "is_international";
    private static final ThreadLocal<Boolean> IN_CONFIG = new ThreadLocal<>();
    private Method mIsInternationalMethod;
    private Method mXunyouMethod;

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        // 部分版本没有加速器的新用户弹窗。两个入口独立查找，不能因缺少一个而跳过另一个。
        mIsInternationalMethod = optionalMember("IsInternational", bridge -> bridge.findMethod(FindMethod.create()
            .matcher(MethodMatcher.create().usingStrings(REGION_KEY))).singleOrNull());
        mXunyouMethod = optionalMember("XunyouDialog", bridge -> bridge.findMethod(FindMethod.create()
            .matcher(MethodMatcher.create().usingStrings("gt_xunyou_net_privacy_alter_not_show")
                .returnType(void.class))).singleOrNull());
        return mIsInternationalMethod != null || mXunyouMethod != null;
    }

    static Object writeFlag(XposedInterface.Chain chain) throws Throwable {
        // 同一配置还写入显卡能力。只替换地区标志，不改调用方持有的参数列表。
        if (REGION_KEY.equals(chain.getArg(0)) && Boolean.TRUE.equals(IN_CONFIG.get())
                && !Boolean.TRUE.equals(chain.getArg(1))) {
            return chain.proceed(new Object[]{REGION_KEY, true});
        }
        return chain.proceed();
    }

    static Object withConfig(XposedInterface.Chain chain) throws Throwable {
        // 嵌套调用沿用外层状态，只有最外层退出时清理，异常路径同样生效。
        if (Boolean.TRUE.equals(IN_CONFIG.get())) return chain.proceed();
        IN_CONFIG.set(true);
        try {
            return chain.proceed();
        } finally {
            IN_CONFIG.remove();
        }
    }

    @Override
    public void init() {
        if (mIsInternationalMethod != null) {
            findAndChainMethod(JSONObject.class, "put", String.class, boolean.class,
                (XposedInterface.Hooker) DisableGameBoosterAds::writeFlag);
            chain(mIsInternationalMethod, DisableGameBoosterAds::withConfig);
        }
        if (mXunyouMethod != null) chain(mXunyouMethod, chain -> null);
    }
}
