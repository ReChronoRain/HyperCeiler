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

import android.app.Dialog;
import android.os.Build;
import android.view.View;

import java.lang.reflect.Method;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class CollapseMiuiTitle extends BaseHook {

    private Class<?> mActionBarCls;

    @Override
    public void init() {
        int opt = PrefsBridge.getStringAsInt("various_collapse_miui_title", 0);
        if (opt < 1 || opt > 4) return;
        String pkg = getPackageName();
        if (Build.VERSION.SDK_INT >= 37
            && ("com.android.settings".equals(pkg) || "com.android.providers.downloads.ui".equals(pkg))
            && hookThreeStateTitle(opt)) return;

        Class<?> abvCls = findClassIfExists("com.miui.internal.widget.AbsActionBarView");
        mActionBarCls = findClassIfExists("miui.app.ActionBar");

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

    // 系统设置和新版下载管理首次布局会重置直接写入标题视图的状态。调用操作栏自己的接口，让布局按用户选择的档位初始化。
    private boolean hookThreeStateTitle(int opt) {
        Class<?> impl = findClassIfExists("miuix.appcompat.internal.app.widget.ActionBarImpl");
        Class<?> view = findClassIfExists("miuix.appcompat.internal.app.widget.ActionBarView");
        if (impl == null || view == null) return false;
        try {
            if (!supportsThreeStateTitle(view)) return false;
            Method getView = impl.getMethod("getActionBarView");
            Method setState = impl.getMethod("setExpandState", int.class, boolean.class, boolean.class);
            Method resize = impl.getMethod("setResizable", boolean.class);
            if (!matchesActionBarMethods(getView, setState, resize)) return false;

            return !hookAllConstructors(impl, createTitleHook(view, getView, setState, resize, opt)).isEmpty();
        } catch (ReflectiveOperationException | SecurityException | LinkageError ignored) {
            return false;
        }
    }

    private static IMethodHook createTitleHook(Class<?> view, Method getView, Method setState, Method resize, int opt) {
        // 三段式标题的值依次为折叠、中等、完全展开。前两档允许滚动调节，后两档保持固定。
        int state = (opt == 1 || opt == 3) ? 0 : 2;
        boolean resizable = opt <= 2;
        return new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Object bar = param.getThisObject();
                Object[] args = param.getArgs();
                if (bar == null || args == null || args.length == 0 || args[0] instanceof Dialog) return;
                try {
                    if (!view.isInstance(getView.invoke(bar))) return;
                    setState.invoke(bar, state, false, true);
                    resize.invoke(bar, resizable);
                } catch (ReflectiveOperationException | IllegalArgumentException ignored) {
                    // 遇到尚未完成初始化的操作栏，保留系统原有布局。
                }
            }
        };
    }

    private static boolean supportsThreeStateTitle(Class<?> view) throws NoSuchMethodException {
        return view.getDeclaredMethod("isMediumTitleState").getReturnType() == boolean.class
            && view.getMethod("getTitleView", int.class).getReturnType() == View.class;
    }

    private static boolean matchesActionBarMethods(Method getView, Method setState, Method resize) {
        return getView.getReturnType() == View.class
            && setState.getReturnType() == void.class && resize.getReturnType() == void.class;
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
