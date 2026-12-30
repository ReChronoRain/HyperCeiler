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
package com.sevtinge.hyperceiler.libhook.rules.various.dialog;

import android.content.res.Configuration;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class DialogCustom extends BaseHook {

    private static final String BACKGROUND = "various_dialog_bg_blur";

    private int mDialogGravity;
    private int mDialogHorizontalMargin;
    private int mDialogBottomMargin;
    private Field mWindowField;
    private Field mParentPanelField;
    private DialogPanelBackground mBackground;
    private boolean mBackgroundOnly;

    public static boolean hasCustomBackground() {
        return PrefsBridge.getBoolean(BACKGROUND + "_custom_enable");
    }

    @Override
    public void init() {
        Class<?> alertControllerCls;
        if ("com.miui.home".equals(getPackageName())) {
            alertControllerCls = findClassIfExists("miui.home.lib.dialog.AlertController");
            if (alertControllerCls == null) {
                alertControllerCls = findClassIfExists("miuix.appcompat.app.AlertController");
            }
        } else {
            alertControllerCls = findClassIfExists("miuix.appcompat.app.AlertController");
        }
        if (alertControllerCls != null && hasCustomBackground()) {
            mBackground = new DialogPanelBackground(BACKGROUND);
            mBackgroundOnly = PrefsBridge.getStringAsInt("various_dialog_gravity", 0) == 0;
            if (mBackgroundOnly) {
                // 默认位置只注册背景。窗口后景仍由原有构造回调处理。
                hookContent(alertControllerCls, findPanelSetup(alertControllerCls), mBackground);
            }
        }
        if (alertControllerCls == null) {
            return;
        }

        mWindowField = findFieldIfExists(alertControllerCls, "mWindow");
        if (mWindowField != null) mWindowField.setAccessible(true);
        mParentPanelField = findFieldIfExists(alertControllerCls, "mParentPanel");
        if (mParentPanelField != null) mParentPanelField.setAccessible(true);

        if (PrefsBridge.getBoolean("various_dialog_window_blur")) {
            final int blurRadius = PrefsBridge.getInt("various_dialog_window_blur_radius", 60);
            hookAllConstructors(alertControllerCls, new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    Window window = getWindow(param.getThisObject());
                    if (window != null) {
                        window.getAttributes().setBlurBehindRadius(blurRadius);
                        window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                    }
                }
            });
        }

        boolean oldMethodFound = false;
        if (mBackgroundOnly) return;
        Method setup = declared(alertControllerCls, "setupDialogPanel", Configuration.class);
        if (setup == null) {
            // 旧版更新入口优先。仅在两个旧入口都不存在时尝试新版装配回调。
            oldMethodFound = hasPanelUpdate(alertControllerCls);
        }

        mDialogGravity = PrefsBridge.getStringAsInt("various_dialog_gravity", 0);
        mDialogHorizontalMargin = PrefsBridge.getInt("various_dialog_margin_horizontal", 0);
        mDialogBottomMargin = PrefsBridge.getInt("various_dialog_margin_bottom", 0);

        if (mDialogGravity == 0) return;
        if (setup == null && !oldMethodFound) setup = findModernPanelSetup(alertControllerCls);
        hookContent(alertControllerCls, setup, mBackground);

        try {
            hookAllMethods(alertControllerCls, "updateParentPanelMarginByWindowInsets", new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    View parentPanel = getParentPanel(param.getThisObject());
                    if (parentPanel == null) return;
                    applyPanelLayout(parentPanel);
                }
            });
        } catch (Exception e) {
            XposedLog.e(TAG, getPackageName(), e);
        }
    }

    private void hookContent(Class<?> alertControllerCls, Method setup, DialogPanelBackground background) {
        IMethodHook panelHook = new IMethodHook() {
            @Override
            public void after(HookParam param) {
                View parentPanel = getParentPanel(param.getThisObject());
                if (parentPanel == null) return;
                if (mDialogGravity != 0) applyPanelLayout(parentPanel);
                if (background != null) background.bind(parentPanel);
            }
        };

        if (setup != null) {
            hookMethod(setup, panelHook);
            if (background != null && "determineCornerRadius".equals(setup.getName())) {
                hookMaterialRefresh(alertControllerCls, background);
            }
        } else {
            hookAllMethods(alertControllerCls, "updateDialogPanel", panelHook);
        }
    }

    private static Method findPanelSetup(Class<?> controller) {
        Method setup = declared(controller, "setupDialogPanel", Configuration.class);
        if (setup != null || hasPanelUpdate(controller)) return setup;
        return findModernPanelSetup(controller);
    }

    // 系统设置 37 的单选框在启动后会再应用一次材质，随后异步清空背景透明度。
    // 只更新已绑定的自定义面板，不重新计算布局，不改变列表项和窗口后景。
    private void hookMaterialRefresh(Class<?> controller, DialogPanelBackground background) {
        Method refresh = declared(controller, "setupMaterial");
        if (!isInstanceSetup(refresh)) return;
        hookMethod(refresh, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                View panel = getParentPanel(param.getThisObject());
                if (panel != null) background.onMaterialChanged(panel);
            }
        });
    }

    private static Method findModernPanelSetup(Class<?> controller) {
        // 下载管理 1261008609 在四参数重载内装配面板。不要同时绑定无参入口。
        Method modern = declared(controller, "setupView", boolean.class, boolean.class, boolean.class, float.class);
        if (!isInstanceSetup(modern)) return null;

        // 带外层裁剪的面板在装配完成后才决定圆角，配置变化时也会再次执行。
        Method corner = declared(controller, "determineCornerRadius");
        return isInstanceSetup(corner) ? corner : modern;
    }

    private static boolean isInstanceSetup(Method method) {
        return method != null && method.getReturnType() == void.class && !Modifier.isStatic(method.getModifiers());
    }

    private static boolean hasPanelUpdate(Class<?> controller) {
        try {
            // 保留旧版所有 updateDialogPanel 重载的优先级。
            for (Method method : controller.getDeclaredMethods()) {
                if ("updateDialogPanel".equals(method.getName())) return true;
            }
            return false;
        } catch (SecurityException | LinkageError ignored) {
            return true;
        }
    }

    private static Method declared(Class<?> controller, String name, Class<?>... types) {
        try {
            return controller.getDeclaredMethod(name, types);
        } catch (NoSuchMethodException | SecurityException | LinkageError ignored) {
            return null;
        }
    }

    private Window getWindow(Object controller) {
        if (mWindowField != null) {
            try {
                return (Window) mWindowField.get(controller);
            } catch (IllegalAccessException ignored) {
            }
        }
        return (Window) getObjectField(controller, "mWindow");
    }

    private View getParentPanel(Object controller) {
        try {
            if (mBackgroundOnly && mParentPanelField == null) {
                mParentPanelField = findFieldIfExists(controller.getClass(), "mParentPanel");
                if (mParentPanelField != null) mParentPanelField.setAccessible(true);
            }
            Object value = mParentPanelField != null ? mParentPanelField.get(controller)
                : getObjectField(controller, "mParentPanel");
            return value instanceof View view ? view : null;
        } catch (IllegalAccessException | RuntimeException ignored) {
            return null;
        }
    }

    private void applyPanelLayout(View parentPanel) {
        if (!(parentPanel.getLayoutParams() instanceof FrameLayout.LayoutParams layoutParams)) {
            return;
        }
        if (mDialogGravity != 0) {
            layoutParams.width = FrameLayout.LayoutParams.MATCH_PARENT;
            layoutParams.gravity = mDialogGravity == 1 ? Gravity.CENTER : Gravity.BOTTOM | Gravity.CENTER;
            layoutParams.setMarginStart(mDialogHorizontalMargin == 0 ? 0 : DisplayUtils.dp2px(mDialogHorizontalMargin));
            layoutParams.setMarginEnd(mDialogHorizontalMargin == 0 ? 0 : DisplayUtils.dp2px(mDialogHorizontalMargin));
            layoutParams.bottomMargin = mDialogGravity == 1 ? 0 : DisplayUtils.dp2px(mDialogBottomMargin);
        }
        parentPanel.setLayoutParams(layoutParams);
    }
}
