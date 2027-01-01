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
/**
 * 优化剪贴板粘贴提示 Toast
 *
 * @author LuoYunXi0407
 */
package com.sevtinge.hyperceiler.libhook.rules.lbe;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class PasteToast extends BaseHook {
    @Override
    public void init() {
        if ("com.miui.securitycenter".equals(getPackageName())) {
            hookSecurityCenter();
            return;
        }
        // 仍由权限管理绘制的版本按实际类名兼容新旧组件。
        Class<?> toastUtil = findClassIfExists("com.hyperos.security.utility.ToastUtil");
        if (toastUtil == null) toastUtil = findClassIfExists("com.lbe.security.utility.ToastUtil");
        if (toastUtil == null) return;

        findAndHookMethod(
            toastUtil,
            "initToastView",
            String.class,
            int.class,
            new IMethodHook() {

                @Override
                public void after(HookParam param) {
                    if (param == null || !(param.getResult() instanceof View view)
                            || !Integer.valueOf(1).equals(param.getArgs()[1])) return;

                    applyStyle(view);
                }
            }
        );
    }

    private void hookSecurityCenter() {
        // 手机管家 13.8 的提示类名已混淆，按稳定的布局资源匹配，避免绑定特定机型的资源编号。
        findAndHookMethod(LayoutInflater.class, "inflate", int.class, ViewGroup.class, new IMethodHook() {
            private int clipLayout = -1;

            @Override
            public void after(HookParam param) {
                if (param == null || !(param.getResult() instanceof View view)) return;
                if (clipLayout == -1) {
                    clipLayout = view.getResources().getIdentifier(
                        "item_toast_read_clip", "layout", "com.miui.securitycenter");
                }
                if (clipLayout == 0 || !Integer.valueOf(clipLayout).equals(param.getArgs()[0])) return;
                // 管家会在布局加载后写入按钮监听，等视图挂载后再应用用户选项。
                view.post(() -> applyStyle(view));
            }
        });
    }

    private static void applyStyle(View view) {
        Context context = view.getContext();
        int id = context.getResources().getIdentifier("closeButton", "id", "android");
        if (id == 0 || !(view.findViewById(id) instanceof TextView btn)) return;

        int opacity = PrefsBridge.getInt("prefs_key_lbe_paste_toast_custom_toast_opacity", 100);
        view.setAlpha(opacity / 100f);
        String label = PrefsBridge.getString("prefs_key_lbe_paste_toast_custom_close_button_text_custom", "");
        if (label != null && !label.isEmpty()) btn.setText(label);

        if (PrefsBridge.getBoolean("prefs_key_lbe_paste_toast_custom_close_button_to_close", false)) {
            // 仅响应用户对当前提示的点击，后续提示仍由系统正常显示。
            btn.setOnClickListener(v -> view.setVisibility(View.GONE));
        }
    }
}
