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
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui;

import static com.sevtinge.hyperceiler.libhook.base.BaseHook.findAndHookConstructor;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class QSColor extends BaseHook {
    private static int titleId = -1;
    private static int statusId = -1;
    private static volatile boolean useCachedViewById = true;

    public static void pluginHook(ClassLoader classLoader) {
        if (PrefsBridge.getBoolean("system_ui_control_center_qs_open_color")) {
            int bg = PrefsBridge.getInt("system_ui_control_center_qs_bg_color", -1);
            int fg = PrefsBridge.getInt("system_ui_control_center_qs_color", -1);
            if (!QSPluginColors.installSmall(classLoader, bg, fg)) {
                installLegacySmall(classLoader, bg, fg);
            }
        }
        if (PrefsBridge.getBoolean("system_ui_control_center_qs_big_open_color")) {
            int bg = PrefsBridge.getInt("system_ui_control_center_qs_big_bg_color", -1);
            int fg = PrefsBridge.getInt("system_ui_control_center_qs_big_color", -1);
            if (!QSPluginColors.installCard(classLoader, bg, fg)) {
                installLegacyCard(classLoader, bg, fg);
            }
        }
    }

    private static void installLegacySmall(ClassLoader classLoader, int bgColor, int color) {
        try {
            findAndHookConstructor("miui.systemui.controlcenter.qs.tileview.QSTileItemIconView", classLoader, Context.class, Context.class, AttributeSet.class, new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    setObjectReplacement("miui.systemui.plugin", "color", "qs_icon_enabled_color", color);
                }
            });
        } catch (Exception | Error ignore) {
            findAndHookConstructor("miui.systemui.controlcenter.qs.tileview.QSTileItemIconView", classLoader, Context.class, Context.class, boolean.class, new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    setObjectReplacement("miui.systemui.plugin", "color", "qs_icon_enabled_color", color);
                }
            });
        }

        // from YunZiA
        BaseHook.findAndHookMethod("miui.systemui.controlcenter.qs.tileview.QSTileItemIconView", classLoader, "getActiveBackgroundDrawable", "com.android.systemui.plugins.qs.QSTile$State", new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Drawable drawable = (Drawable) param.getResult();
                if (drawable instanceof GradientDrawable) {
                    ((GradientDrawable) drawable).setColor(bgColor);
                    param.setResult(drawable);
                }
            }
        });

        // @deprecated 16.0.4.83.0
        try {
            BaseHook.findAndHookMethod("miui.systemui.controlcenter.qs.tileview.QSTileItemIconView", classLoader, "updateIcon", "com.android.systemui.plugins.qs.QSTile$State", boolean.class, boolean.class, new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    BaseHook.setObjectField(param.getThisObject(), "iconColor", color);
                }
            });
        } catch (Throwable ignore) {}
    }

    private static void installLegacyCard(ClassLoader classLoader, int bigBgColor, int bigColor) {
        findAndHookConstructor("miui.systemui.controlcenter.qs.tileview.QSCardItemIconView", classLoader, Context.class, Context.class, AttributeSet.class, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                setObjectReplacement("miui.systemui.plugin", "color", "qs_icon_enabled_color", bigColor);
            }
        });

        findAndHookConstructor("miui.systemui.controlcenter.qs.tileview.QSCardItemView", classLoader, Context.class, AttributeSet.class, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                LinearLayout linearLayout = (LinearLayout) param.getThisObject();
                int cornerRadius = linearLayout.getContext().getResources().getIdentifier("control_center_universal_corner_radius", "dimen", "miui.systemui.plugin");
                cornerRadiusF = cornerRadius == 0 ? -1 :
                    linearLayout.getContext().getResources().getDimensionPixelSize(cornerRadius);
                id = linearLayout.getContext().getResources().getIdentifier("qs_card_wifi_background_enabled", "drawable", "miui.systemui.plugin");
            }
        });

        BaseHook.findAndHookMethod("miui.systemui.controlcenter.qs.tileview.QSCardItemView", classLoader, "updateBackground", new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Object state = BaseHook.getObjectField(param.getThisObject(), "state");
                if (state == null) return; // The plugin can update before state binding.
                int i = BaseHook.getIntField(state, "state");
                LinearLayout linearLayout = (LinearLayout) param.getThisObject();
                if (i == 2) {
                    if (id <= 0) {
                        XposedLog.w("QSColor", "Card background unavailable");
                        return;
                    }
                    Context context = linearLayout.getContext();
                    Drawable drawable = context.getResources().getDrawable(id, context.getTheme());
                    if (drawable == null) return;
                    drawable.mutate().setTint(bigBgColor);
                    linearLayout.setBackground(drawable);
                }
            }
        });

        BaseHook.findAndHookMethod("miui.systemui.controlcenter.qs.tileview.QSCardItemView", classLoader, "setCornerRadius", float.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                if (cornerRadiusF != -1) {
                    param.getArgs()[0] = cornerRadiusF;
                }
            }
        });

        BaseHook.findAndHookMethod("miui.systemui.controlcenter.qs.tileview.QSCardItemView", classLoader, "updateState", "com.android.systemui.plugins.qs.QSTile$State", boolean.class, boolean.class, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Object state = param.getArgs()[0];
                int i = BaseHook.getIntField(state, "state");
                if (i == 2) {
                    Context context = ((LinearLayout) param.getThisObject()).getContext();
                    resolveCardTextIds(context);
                    TextView textView, textView1;

                    if (useCachedViewById) {
                        try {
                            textView = (TextView) BaseHook.callMethod(param.getThisObject(), "_$_findCachedViewById", titleId);
                            textView1 = (TextView) BaseHook.callMethod(param.getThisObject(), "_$_findCachedViewById", statusId);
                        } catch (Throwable ignore) {
                            useCachedViewById = false;
                            textView = null;
                            textView1 = null;
                        }
                    } else {
                        textView = null;
                        textView1 = null;
                    }

                    if (textView == null || textView1 == null) {
                        // 17.0.1.19.4 变更
                        Object binding = BaseHook.callMethod(param.getThisObject(), "getBinding");
                        textView = (TextView) BaseHook.getObjectField(binding, "title");
                        textView1 = (TextView) BaseHook.getObjectField(binding, "status");
                    }
                    textView.setTextColor(bigColor);
                    textView1.setTextColor(bigColor);
                }
            }
        });

        // @deprecated unknown version
        try {
            BaseHook.findAndHookMethod("miui.systemui.controlcenter.qs.tileview.QSCardItemIconView", classLoader, "setIcon", "com.android.systemui.plugins.qs.QSTile$State", boolean.class, new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    BaseHook.setObjectField(param.getThisObject(), "iconColor", bigColor);
                }
            });
        } catch (Throwable ignore) {}
    }

    private static void resolveCardTextIds(Context context) {
        if (titleId == -1) {
            titleId = context.getResources().getIdentifier("title", "id", "miui.systemui.plugin");
        }
        if (statusId == -1) {
            statusId = context.getResources().getIdentifier("status", "id", "miui.systemui.plugin");
        }
    }

    public static int id = -1;
    public static float cornerRadiusF = -1;

    @Override
    public void init() {
        if (PrefsBridge.getBoolean("system_ui_control_center_qs_open_color")) {
            int color = PrefsBridge.getInt("system_ui_control_center_qs_color", -1);
            findAndHookConstructor("com.android.systemui.qs.tileimpl.MiuiQSIconViewImpl", Context.class, new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    BaseHook.setObjectField(param.getThisObject(), "mIconColorEnabled", color);
                    setObjectReplacement("com.android.systemui", "color", "qs_tile_icon_enabled_color", color);
                }
            });
        }
    }
}
