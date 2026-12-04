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
package com.sevtinge.hyperceiler.libhook.rules.various.system;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class CollapseMiuiTitle extends BaseHook {

    private Class<?> mActionBarCls;

    @Override
    public void init() {
        Class<?> abvCls = findClassIfExists("com.miui.internal.widget.AbsActionBarView");
        mActionBarCls = findClassIfExists("miui.app.ActionBar");

        int opt = PrefsBridge.getStringAsInt("various_collapse_miui_title", 0);

        if (abvCls != null) {
            final Object expandObj = resolveActionBarState(false);
            final Object collapseObj = resolveActionBarState(true);
            final int stateExpand = expandObj instanceof Integer i ? i : 1;
            final int stateCollapse = collapseObj instanceof Integer i ? i : 0;
            hookAllConstructors(abvCls, new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    com.sevtinge.hyperceiler.libhook.base.BaseHook.setIntField(param.getThisObject(), "mExpandState", stateExpand);
                    com.sevtinge.hyperceiler.libhook.base.BaseHook.setIntField(param.getThisObject(), "mInnerExpandState", stateCollapse);
                    if (opt == 2)
                        com.sevtinge.hyperceiler.libhook.base.BaseHook.setBooleanField(param.getThisObject(), "mResizable", false);
                }
            });
        }

        abvCls = findClassIfExists("miuix.appcompat.internal.app.widget.ActionBarView");
        if (abvCls != null) {
            final Object targetExpandState = resolveActionBarState(opt == 1 || opt == 3);
            final boolean resizable = !(opt == 3 || opt == 4);
            hookAllConstructors(abvCls, new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    try {
                        if (targetExpandState != null) {
                            com.sevtinge.hyperceiler.libhook.base.BaseHook.callMethod(param.getThisObject(), "setExpandState", targetExpandState);
                        }
                        com.sevtinge.hyperceiler.libhook.base.BaseHook.callMethod(param.getThisObject(), "setResizable", resizable);
                    } catch (Throwable ignore) {
                    }
                }
            });
        }
    }

    private Object resolveActionBarState(boolean collapse) {
        if (mActionBarCls == null) return null;
        try {
            return com.sevtinge.hyperceiler.libhook.base.BaseHook.getStaticObjectField(
                mActionBarCls, collapse ? "STATE_COLLAPSE" : "STATE_EXPAND");
        } catch (Throwable ignore) {
            return null;
        }
    }
}
