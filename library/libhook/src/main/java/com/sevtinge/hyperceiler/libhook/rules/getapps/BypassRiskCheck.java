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

package com.sevtinge.hyperceiler.libhook.rules.getapps;

import static com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.getPackageVersionCode;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.util.ArrayList;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** Bypasses GetApps risk check warnings when the app security check classes are present. */
public class BypassRiskCheck extends BaseHook {
    private static final String RISK_APP_VIEW =
        "com.xiaomi.market.business_ui.main.mine.app_security.check_page.risk_app.AppSecurityRiskAppView";
    private static final String CHECK_MANAGER =
        "com.xiaomi.market.business_ui.main.mine.app_security.AppSecurityCheckManager";
    private static final String TOTAL_RESULT =
        "com.xiaomi.market.common.component.componentbeans.TotalResult";
    private static final String CHECK_RULES_COMPANION =
        "com.xiaomi.market.common.component.componentbeans.AppSecurityCheckRules$Companion";
    private static final String CHECK_RESULT =
        "com.xiaomi.market.common.component.componentbeans.AppSecurityCheckResult";

    private volatile Object mTotalExcellent;

    private Object getTotalExcellent() {
        Object cached = mTotalExcellent;
        if (cached != null) return cached;
        Class<?> totalResultCls = findClassIfExists(TOTAL_RESULT);
        if (totalResultCls == null) return null;
        Object val = getStaticObjectField(totalResultCls, "TOTAL_EXCELLENT");
        mTotalExcellent = val;
        return val;
    }

    @Override
    public void init() {
        if (findClassIfExists(RISK_APP_VIEW) == null && findClassIfExists(CHECK_MANAGER) == null) {
            return;
        }
        boolean isNew = getPackageVersionCode(getLpparam()) >= 40005740;
        if (isNew) {
            initNewHooks();
        } else {
            initLegacyHooks();
        }
        hookSharedTargets();
    }

    private void initNewHooks() {
        hookAllMethods(RISK_APP_VIEW, "updateResultStatus", new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.getArgs()[0] = 0;
            }
        });
        Class<?> result = findClassIfExists(CHECK_RESULT);
        if (result == null) {
            result = findClassIfExists(CHECK_RULES_COMPANION);
        }
        if (result != null) {
            findAndHookMethod(result, "getTotalResult", new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    param.setResult(getTotalExcellent());
                }
            });
        }
        findAndHookMethod(CHECK_MANAGER, "getRiskResultTxtByMine", int.class, int.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.getArgs()[1] = 0;
            }
        });
    }

    private void initLegacyHooks() {
        findAndHookMethod("com.xiaomi.market.common.component.componentbeans.UnknownAppResult", "isExcellent", new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.setResult(true);
            }
        });
        findAndHookMethod("com.xiaomi.market.common.component.componentbeans.RiskAppResult", "isExcellent", new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.setResult(true);
            }
        });
        findAndHookMethod("com.xiaomi.market.business_ui.main.mine.app_security.check_page.unknown_app.AppSecurityUnknownAppView", "setListOpenImageStatus", new IMethodHook() {
            @Override
            public void before(HookParam param) {
                setObjectField(param.getThisObject(), "unknownModelList", new ArrayList<>());
            }
        });
        findAndHookMethod(CHECK_RULES_COMPANION, "getTotalResult", "com.xiaomi.market.common.component.componentbeans.AppSecurityCheckRules", "com.xiaomi.market.common.component.componentbeans.GuardResult", "com.xiaomi.market.common.component.componentbeans.RiskAppResult", "com.xiaomi.market.common.component.componentbeans.UnknownAppResult", new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.setResult(getTotalExcellent());
            }
        });
    }

    private void hookSharedTargets() {
        findAndHookMethod(RISK_APP_VIEW, "setListOpenImageStatus", new IMethodHook() {
            @Override
            public void before(HookParam param) {
                setObjectField(param.getThisObject(), "riskModelList", new ArrayList<>());
            }
        });
        findAndHookMethod(CHECK_MANAGER, "getSecurityResultTxtByPage", TOTAL_RESULT, int.class, int.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.getArgs()[0] = getTotalExcellent();
                param.getArgs()[2] = 0;
            }
        });
    }
}
