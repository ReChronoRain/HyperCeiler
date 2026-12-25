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

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** Removes the AI Writing button from the floating text selection menu. */
public class DisableAiWritingMenu extends BaseHook {

    private static final String CUST_FEATURE_SERVER_CLASS =
        "com.miui.server.HyperOSCustFeatureResolveServer";
    private static final String METHOD_GET_BOOL_FEATURE = "getCustResolveBooleanFeature";
    private static final String FEATURE_BLOCK_AI_FOR_REGION = "editor_block_ai_for_region";

    @Override
    public void init() {
        Class<?> custFeatureServer = findClassIfExists(CUST_FEATURE_SERVER_CLASS);
        if (custFeatureServer == null) {
            XposedLog.w(TAG, getPackageName(), "Class not found: " + CUST_FEATURE_SERVER_CLASS);
            return;
        }
        findAndHookMethod(custFeatureServer, METHOD_GET_BOOL_FEATURE, String.class, boolean.class,
            new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    Object[] args = param.getArgs();
                    if (args != null && args.length > 0 && FEATURE_BLOCK_AI_FOR_REGION.equals(args[0])) {
                        param.setResult(true);
                    }
                }
            });
    }
}
