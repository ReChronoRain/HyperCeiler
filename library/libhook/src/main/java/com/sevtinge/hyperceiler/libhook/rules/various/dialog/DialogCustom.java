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
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.BlurUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class DialogCustom extends BaseHook {

    private int mDialogGravity;
    private int mDialogHorizontalMargin;
    private int mDialogBottomMargin;
    private Field mWindowField;
    private Field mParentPanelField;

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
        if (alertControllerCls == null) {
            return;
        }

        if (PrefsBridge.getBoolean("various_dialog_window_blur")) {
            hookWindowBlur(alertControllerCls);
        }
        // 后景模糊属于窗口。保留系统默认位置时，禁止注册面板重排和边距回调。
        mDialogGravity = PrefsBridge.getStringAsInt("various_dialog_gravity", 0);
        if (mDialogGravity != 0) hookPanel(alertControllerCls);
    }

    private void hookWindowBlur(Class<?> alertControllerCls) {
        mWindowField = findFieldIfExists(alertControllerCls, "mWindow");
        if (mWindowField != null) mWindowField.setAccessible(true);
        final int blurRadius = Math.max(0, Math.min(300,
            PrefsBridge.getInt("various_dialog_window_blur_radius", 60)));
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

    private void hookPanel(Class<?> alertControllerCls) {
        mParentPanelField = findFieldIfExists(alertControllerCls, "mParentPanel");
        if (mParentPanelField != null) mParentPanelField.setAccessible(true);

        boolean oldMethodFound = false;
        for (Method method : alertControllerCls.getDeclaredMethods()) {
            if ("setupDialogPanel".equals(method.getName())) {
                oldMethodFound = true;
                XposedLog.i(TAG, getPackageName(), method.getName());
                break;
            }
        }

        mDialogHorizontalMargin = PrefsBridge.getInt("various_dialog_margin_horizontal", 0);
        mDialogBottomMargin = PrefsBridge.getInt("various_dialog_margin_bottom", 0);

        IMethodHook panelHook = new IMethodHook() {
            @Override
            public void after(HookParam param) {
                View parentPanel = getParentPanel(param.getThisObject());
                if (parentPanel == null) return;
                applyPanelLayout(parentPanel);
                new BlurUtils(parentPanel, "various_dialog_bg_blur");
            }
        };

        if (oldMethodFound) {
            XposedLog.i(TAG, getPackageName(), "oldMethod found.");
            findAndHookMethod(alertControllerCls, "setupDialogPanel", Configuration.class, panelHook);
        } else {
            XposedLog.i(TAG, getPackageName(), "oldMethod not found.");
            hookAllMethods(alertControllerCls, "updateDialogPanel", panelHook);
        }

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

    private Window getWindow(Object controller) {
        try {
            Object value = mWindowField != null ? mWindowField.get(controller)
                : getObjectField(controller, "mWindow");
            return value instanceof Window window ? window : null;
        } catch (IllegalAccessException | RuntimeException ignored) {
            // 窗口字段不可用或类型变化时保留原厂行为。
            return null;
        }
    }

    private View getParentPanel(Object controller) {
        if (mParentPanelField != null) {
            try {
                return (View) mParentPanelField.get(controller);
            } catch (IllegalAccessException ignored) {
            }
        }
        return (View) getObjectField(controller, "mParentPanel");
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
