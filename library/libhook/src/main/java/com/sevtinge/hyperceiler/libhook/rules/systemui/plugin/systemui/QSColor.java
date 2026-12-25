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
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class QSColor extends BaseHook {
    private static final String TAG = "QSColor";
    private static final String PLUGIN_PKG = "miui.systemui.plugin";
    private static final String QS_TILE_ITEM_ICON_VIEW =
            "miui.systemui.controlcenter.qs.tileview.QSTileItemIconView";
    private static final String QS_CARD_ITEM_ICON_VIEW =
            "miui.systemui.controlcenter.qs.tileview.QSCardItemIconView";
    private static final String QS_CARD_ITEM_VIEW =
            "miui.systemui.controlcenter.qs.tileview.QSCardItemView";
    private static final String QS_STATE_CLASS = "com.android.systemui.plugins.qs.QSTile$State";
    private static final String COMMON_UTILS_CLASS = "miui.systemui.util.CommonUtils";
    private static final String FIELD_STATE = "state";
    private static final String FIELD_DEFAULT_ICON_COLOR = "defaultIconColor";
    private static final String FIELD_CELL_ICON_COLOR = "miuiCellularTileIconColor";
    private static final String RES_ICON_ENABLED_COLOR = "qs_icon_enabled_color";
    private static final String TYPE_COLOR = "color";
    private static final String[] SMALL_ICON_COLOR_FIELDS = {
            FIELD_DEFAULT_ICON_COLOR,
            FIELD_CELL_ICON_COLOR,
            "quietModeTileIconColor",
            "paperModeTileIconColor",
            "muteTileIconColor",
            "autoBrightnessTileIconColor",
            "miuiFlashlightTileIconColor",
            "powerSaferTileIconColor"
    };

    private static boolean small = false;
    private static int bgColor = -1;
    private static int color = -1;
    private static boolean big = false;

    private static int bigBgColor = -1;
    private static int bigColor = -1;
    private static int titleId = -1;
    private static int statusId = -1;
    private static volatile boolean useCachedViewById = true;

    public static int id = 0;
    public static float cornerRadiusF = -1;

    public static void pluginHook(ClassLoader classLoader) {
        load();
        if (small) {
            hookSmallTiles(classLoader);
        }
        if (big) {
            hookBigTiles(classLoader);
        }
    }

    private static void hookSmallTiles(ClassLoader classLoader) {
        boolean hookedIconColors = hookSmallIconColors(classLoader);
        if (!hookedIconColors) {
            hookLegacySmallIconColor(classLoader);
        }
        hookSmallBlendOptOut(classLoader);
        findAndHookMethod(QS_TILE_ITEM_ICON_VIEW, classLoader,
                "getActiveBackgroundDrawable", QS_STATE_CLASS, new IMethodHook() {
                    @Override
                    public void after(HookParam param) {
                        if (isCardTile(param.getThisObject())) {
                            return;
                        }
                        Drawable drawable = (Drawable) param.getResult();
                        if (drawable != null) {
                            param.setResult(applySolidColor(drawable, bgColor));
                        }
                    }
                });
        hookLegacySmallIconField(classLoader);
    }

    private static boolean hookSmallIconColors(ClassLoader classLoader) {
        try {
            findAndHookMethod(QS_TILE_ITEM_ICON_VIEW, classLoader, "updateResources", new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    if (isCardTile(param.getThisObject())) {
                        return;
                    }
                    applyIconColorFields(param.getThisObject(), SMALL_ICON_COLOR_FIELDS, color);
                }
            });
            return true;
        } catch (Throwable ignore) {
            return false;
        }
    }

    private static void hookLegacySmallIconColor(ClassLoader classLoader) {
        try {
            findAndHookConstructor(QS_TILE_ITEM_ICON_VIEW, classLoader,
                    Context.class, Context.class, AttributeSet.class, new IMethodHook() {
                        @Override
                        public void after(HookParam param) {
                            setObjectReplacement(PLUGIN_PKG, TYPE_COLOR, RES_ICON_ENABLED_COLOR, color);
                        }
                    });
        } catch (Exception | Error ignore) {
            findAndHookConstructor(QS_TILE_ITEM_ICON_VIEW, classLoader,
                    Context.class, Context.class, boolean.class, new IMethodHook() {
                        @Override
                        public void after(HookParam param) {
                            setObjectReplacement(PLUGIN_PKG, TYPE_COLOR, RES_ICON_ENABLED_COLOR, color);
                        }
                    });
        }
    }

    private static void hookSmallBlendOptOut(ClassLoader classLoader) {
        try {
            findAndHookMethod(QS_TILE_ITEM_ICON_VIEW, classLoader, "getApplyBlendStyle", new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    Object target = param.getThisObject();
                    if (!isCardTile(target) && isStateActive(target)) {
                        param.setResult(false);
                    }
                }
            });
        } catch (Throwable ignore) {
            // Older plugin versions do not use blend-mode tile backgrounds.
        }
    }

    private static void hookLegacySmallIconField(ClassLoader classLoader) {
        try {
            findAndHookMethod(QS_TILE_ITEM_ICON_VIEW, classLoader,
                    "updateIcon", QS_STATE_CLASS, boolean.class, boolean.class, new IMethodHook() {
                        @Override
                        public void before(HookParam param) {
                            setObjectField(param.getThisObject(), "iconColor", color);
                        }
                    });
        } catch (Throwable ignore) {
            // Deprecated since plugin 16.0.4.83.0.
        }
    }

    private static void hookBigTiles(ClassLoader classLoader) {
        boolean hookedIconColors = hookBigIconColors(classLoader);
        if (!hookedIconColors) {
            findAndHookConstructor(QS_CARD_ITEM_ICON_VIEW, classLoader,
                    Context.class, Context.class, AttributeSet.class, new IMethodHook() {
                        @Override
                        public void after(HookParam param) {
                            setObjectReplacement(PLUGIN_PKG, TYPE_COLOR, RES_ICON_ENABLED_COLOR, bigColor);
                        }
                    });
        }
        findAndHookConstructor(QS_CARD_ITEM_VIEW, classLoader,
                Context.class, AttributeSet.class, new IMethodHook() {
                    @Override
                    public void after(HookParam param) {
                        resolveCardResources(((LinearLayout) param.getThisObject()).getContext());
                    }
                });
        hookBigCardBackground(classLoader);
        hookBigCardCornerRadius(classLoader);
        hookBigCardText(classLoader);
        hookLegacyBigIconField(classLoader);
    }

    private static boolean hookBigIconColors(ClassLoader classLoader) {
        try {
            String[] fields = {FIELD_DEFAULT_ICON_COLOR, FIELD_CELL_ICON_COLOR};
            findAndHookMethod(QS_CARD_ITEM_ICON_VIEW, classLoader, "updateResources", new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    applyIconColorFields(param.getThisObject(), fields, bigColor);
                }
            });
            return true;
        } catch (Throwable ignore) {
            return false;
        }
    }

    private static void hookBigCardBackground(ClassLoader classLoader) {
        try {
            findAndHookMethod(QS_CARD_ITEM_VIEW, classLoader,
                    "updateBlurBlendBackground", boolean.class, new IMethodHook() {
                        @Override
                        public void before(HookParam param) {
                            if (isStateActive(param.getThisObject())) {
                                applyBigCardBackground(param.getThisObject(), classLoader);
                                param.setResult(null);
                            }
                        }
                    });
        } catch (Throwable ignore) {
            // Older plugin versions do not have updateBlurBlendBackground.
        }
        IMethodHook bgHook = new IMethodHook() {
            @Override
            public void after(HookParam param) {
                if (isStateActive(param.getThisObject())) {
                    applyBigCardBackground(param.getThisObject(), classLoader);
                }
            }
        };
        try {
            findAndHookMethod(QS_CARD_ITEM_VIEW, classLoader,
                    "updateBackground", boolean.class, boolean.class, bgHook);
        } catch (Throwable ignore) {
            findAndHookMethod(QS_CARD_ITEM_VIEW, classLoader, "updateBackground", bgHook);
        }
    }

    private static void hookBigCardCornerRadius(ClassLoader classLoader) {
        findAndHookMethod(QS_CARD_ITEM_VIEW, classLoader,
                "setCornerRadius", float.class, new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        if (cornerRadiusF != -1) {
                            param.getArgs()[0] = cornerRadiusF;
                        }
                    }
                });
    }

    private static void hookBigCardText(ClassLoader classLoader) {
        findAndHookMethod(QS_CARD_ITEM_VIEW, classLoader,
                "updateState", QS_STATE_CLASS, boolean.class, boolean.class, new IMethodHook() {
                    @Override
                    public void after(HookParam param) {
                        Object state = param.getArgs()[0];
                        if (state == null || getIntField(state, FIELD_STATE) != 2) {
                            return;
                        }
                        applyBigCardTextColor(param.getThisObject());
                    }
                });
    }

    private static void applyBigCardTextColor(Object cardView) {
        Context context = ((LinearLayout) cardView).getContext();
        resolveCardTextIds(context);
        TextView titleView = null;
        TextView statusView = null;
        if (useCachedViewById) {
            try {
                titleView = (TextView) callMethod(cardView, "_$_findCachedViewById", titleId);
                statusView = (TextView) callMethod(cardView, "_$_findCachedViewById", statusId);
            } catch (Throwable ignore) {
                useCachedViewById = false;
            }
        }
        if (titleView == null || statusView == null) {
            Object binding = callMethod(cardView, "getBinding");
            if (binding != null) {
                titleView = (TextView) getObjectField(binding, "title");
                statusView = (TextView) getObjectField(binding, "status");
            }
        }
        if (titleView != null) {
            titleView.setTextColor(bigColor);
        }
        if (statusView != null) {
            statusView.setTextColor(bigColor);
        }
    }

    private static void hookLegacyBigIconField(ClassLoader classLoader) {
        try {
            findAndHookMethod(QS_CARD_ITEM_ICON_VIEW, classLoader,
                    "setIcon", QS_STATE_CLASS, boolean.class, new IMethodHook() {
                        @Override
                        public void before(HookParam param) {
                            setObjectField(param.getThisObject(), "iconColor", bigColor);
                        }
                    });
        } catch (Throwable ignore) {
            // Deprecated in newer plugin versions.
        }
    }

    private static void applyBigCardBackground(Object target, ClassLoader classLoader) {
        LinearLayout cardView = (LinearLayout) target;
        Context context = cardView.getContext();
        resolveCardResources(context);
        if (id <= 0) {
            XposedLog.w(TAG, "QSCardItemView enabled background drawable id not found");
            return;
        }
        clearCardBlurBlend(cardView, classLoader);
        Drawable drawable = context.getTheme().getDrawable(id);
        if (drawable == null) {
            return;
        }
        drawable = applySolidColor(drawable, bigBgColor);
        cardView.setBackground(drawable);
    }

    private static void clearCardBlurBlend(LinearLayout cardView, ClassLoader classLoader) {
        try {
            callMethod(cardView, "cleanBlendAnimation");
        } catch (Throwable ignore) {
            // Older plugin versions do not have cleanBlendAnimation.
        }
        try {
            callMethod(cardView, "cancelAlphaAnimation");
        } catch (Throwable ignore) {
            // Older plugin versions do not have cancelAlphaAnimation.
        }
        try {
            Class<?> commonUtils = findClassIfExists(COMMON_UTILS_CLASS, classLoader);
            if (commonUtils != null) {
                Object instance = getStaticObjectField(commonUtils, "INSTANCE");
                if (instance != null) {
                    callMethod(instance, "clearMiBlurBlendEffect", cardView);
                }
            }
        } catch (Throwable ignore) {
            // Older plugin versions do not have clearMiBlurBlendEffect.
        }
    }

    private static Drawable applySolidColor(Drawable drawable, int colorValue) {
        Drawable mutated = drawable.mutate();
        if (mutated instanceof GradientDrawable) {
            ((GradientDrawable) mutated).setColor(colorValue);
        } else {
            mutated.setTint(colorValue);
        }
        return mutated;
    }

    private static void applyIconColorFields(Object target, String[] fieldNames, int colorValue) {
        for (String fieldName : fieldNames) {
            try {
                setIntField(target, fieldName, colorValue);
            } catch (Throwable ignore) {
                // Field may not exist on older plugin versions.
            }
        }
    }

    private static boolean isCardTile(Object target) {
        try {
            return getBooleanField(target, "card");
        } catch (Throwable ignore) {
            return false;
        }
    }

    private static boolean isStateActive(Object target) {
        try {
            Object state = getObjectField(target, FIELD_STATE);
            return state != null && getIntField(state, FIELD_STATE) == 2;
        } catch (Throwable ignore) {
            return false;
        }
    }

    private static void resolveCardResources(Context context) {
        Resources res = context.getResources();
        if (cornerRadiusF == -1) {
            int radiusId = res.getIdentifier("control_center_universal_corner_radius", "dimen", PLUGIN_PKG);
            if (radiusId != 0) {
                cornerRadiusF = res.getDimensionPixelSize(radiusId);
            }
        }
        if (id <= 0) {
            id = res.getIdentifier("qs_card_background_enabled", "drawable", PLUGIN_PKG);
            if (id <= 0) {
                id = res.getIdentifier("qs_card_wifi_background_enabled", "drawable", PLUGIN_PKG);
            }
        }
    }

    private static void resolveCardTextIds(Context context) {
        if (titleId <= 0) {
            titleId = context.getResources().getIdentifier("title", "id", PLUGIN_PKG);
        }
        if (statusId <= 0) {
            statusId = context.getResources().getIdentifier("status", "id", PLUGIN_PKG);
        }
    }

    public static void load() {
        small = PrefsBridge.getBoolean("system_ui_control_center_qs_open_color");
        big = PrefsBridge.getBoolean("system_ui_control_center_qs_big_open_color");
        bgColor = PrefsBridge.getInt("system_ui_control_center_qs_bg_color", -1);
        color = PrefsBridge.getInt("system_ui_control_center_qs_color", -1);
        bigBgColor = PrefsBridge.getInt("system_ui_control_center_qs_big_bg_color", -1);
        bigColor = PrefsBridge.getInt("system_ui_control_center_qs_big_color", -1);
    }

    @Override
    public void init() {
        load();
        if (small) {
            findAndHookConstructor("com.android.systemui.qs.tileimpl.MiuiQSIconViewImpl", Context.class, new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    setObjectField(param.getThisObject(), "mIconColorEnabled", color);
                    setObjectReplacement("com.android.systemui", TYPE_COLOR, "qs_tile_icon_enabled_color", color);
                }
            });
        }
    }
}
