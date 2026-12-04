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
package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.view.View;
import android.view.ViewParent;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.R;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool;

import java.lang.reflect.Method;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class NotificationColor extends BaseHook {
    private static final String CLASS_NOTIFICATION_UTIL =
        "com.android.systemui.statusbar.notification.utils.NotificationUtil";
    private static final String CLASS_EXPANDABLE_NOTIFICATION_ROW =
        "com.android.systemui.statusbar.notification.row.ExpandableNotificationRow";

    private static final class BlendPalette {
        final int[] stockFocusHeadsUp;
        final int[] modFocusHeadsUp;
        final int[] stockFocusShade;
        final int[] modFocusShade;
        final int[] stockFocusKeyguard;
        final int[] modFocusKeyguard;

        final int[] stockMediaShade;
        final int[] modMediaShade;
        final int[] stockMediaKeyguard;
        final int[] modMediaKeyguard;

        final int[] stockNotifHeadsUp;
        final int[] modNotifHeadsUp;
        final int[] stockNotifShade;
        final int[] modNotifShade;
        final int[] stockNotifKeyguard;
        final int[] modNotifKeyguard;

        BlendPalette(
            int[] stockFocusHeadsUp, int[] modFocusHeadsUp,
            int[] stockFocusShade, int[] modFocusShade,
            int[] stockFocusKeyguard, int[] modFocusKeyguard,
            int[] stockMediaShade, int[] modMediaShade,
            int[] stockMediaKeyguard, int[] modMediaKeyguard,
            int[] stockNotifHeadsUp, int[] modNotifHeadsUp,
            int[] stockNotifShade, int[] modNotifShade,
            int[] stockNotifKeyguard, int[] modNotifKeyguard
        ) {
            this.stockFocusHeadsUp = stockFocusHeadsUp;
            this.modFocusHeadsUp = modFocusHeadsUp;
            this.stockFocusShade = stockFocusShade;
            this.modFocusShade = modFocusShade;
            this.stockFocusKeyguard = stockFocusKeyguard;
            this.modFocusKeyguard = modFocusKeyguard;
            this.stockMediaShade = stockMediaShade;
            this.modMediaShade = modMediaShade;
            this.stockMediaKeyguard = stockMediaKeyguard;
            this.modMediaKeyguard = modMediaKeyguard;
            this.stockNotifHeadsUp = stockNotifHeadsUp;
            this.modNotifHeadsUp = modNotifHeadsUp;
            this.stockNotifShade = stockNotifShade;
            this.modNotifShade = modNotifShade;
            this.stockNotifKeyguard = stockNotifKeyguard;
            this.modNotifKeyguard = modNotifKeyguard;
        }
    }

    private volatile BlendPalette mLightPalette;
    private volatile BlendPalette mNightPalette;
    private Class<?> mExpandableRowClass;
    private Method mIsHeadsUpStateMethod;
    private boolean mAdvanced;

    @Override
    public void init() {
        mAdvanced = PrefsBridge.getBoolean("system_ui_control_center_opt_notification_element_background_color_advanced");
        if (hookApplyElementViewBlend()) return;
        registerLegacyResReplacements();
    }

    private boolean hookApplyElementViewBlend() {
        Class<?> utilClass = findClassIfExists(CLASS_NOTIFICATION_UTIL);
        if (utilClass == null) return false;

        Method applyMethod = findMethodExactIfExists(
            utilClass,
            "applyElementViewBlend",
            Context.class,
            View.class,
            boolean.class,
            int[].class,
            boolean.class
        );
        if (applyMethod == null) return false;

        mExpandableRowClass = findClassIfExists(CLASS_EXPANDABLE_NOTIFICATION_ROW);
        if (mExpandableRowClass != null) {
            mIsHeadsUpStateMethod = findMethodExactIfExists(mExpandableRowClass, "isHeadsUpState");
        }

        findAndHookMethod(
            utilClass,
            "applyElementViewBlend",
            Context.class,
            View.class,
            boolean.class,
            int[].class,
            boolean.class,
            new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    Context ctx = (Context) param.getArgs()[0];
                    View view = (View) param.getArgs()[1];
                    int[] blend = (int[]) param.getArgs()[3];
                    if (ctx == null || blend == null || blend.length < 4) return;

                    BlendPalette palette = getOrBuildPalette(ctx);
                    if (palette == null) return;

                    if (blend.length >= 6) {
                        int c1 = blend[0];
                        int c2 = blend[2];
                        int c3 = blend[4];
                        if (mAdvanced && matches3(c1, c2, c3, palette.stockFocusKeyguard)) {
                            apply3(blend, palette.modFocusKeyguard);
                        } else if (mAdvanced && matches3(c1, c2, c3, palette.stockMediaKeyguard)) {
                            apply3(blend, palette.modMediaKeyguard);
                        } else if (matches3(c1, c2, c3, palette.stockFocusHeadsUp)
                            && matches3(c1, c2, c3, palette.stockFocusShade)) {
                            apply3(blend, isHeadsUpView(view) ? palette.modFocusHeadsUp : palette.modFocusShade);
                        } else if (matches3(c1, c2, c3, palette.stockFocusHeadsUp)) {
                            apply3(blend, palette.modFocusHeadsUp);
                        } else if (matches3(c1, c2, c3, palette.stockFocusShade)) {
                            apply3(blend, palette.modFocusShade);
                        } else if (matches3(c1, c2, c3, palette.stockMediaShade)) {
                            apply3(blend, palette.modMediaShade);
                        }
                    } else {
                        int c1 = blend[0];
                        int c2 = blend[2];
                        if (mAdvanced && matches2(c1, c2, palette.stockNotifKeyguard)) {
                            apply2(blend, palette.modNotifKeyguard);
                        } else if (matches2(c1, c2, palette.stockNotifHeadsUp)) {
                            apply2(blend, palette.modNotifHeadsUp);
                        } else if (matches2(c1, c2, palette.stockNotifShade)) {
                            apply2(blend, palette.modNotifShade);
                        }
                    }
                }
            }
        );
        return true;
    }

    private boolean isHeadsUpView(View view) {
        if (view == null || mExpandableRowClass == null || mIsHeadsUpStateMethod == null) return false;
        ViewParent p = view.getParent();
        for (int depth = 0; depth < 8 && p != null; depth++) {
            if (mExpandableRowClass.isInstance(p)) {
                try {
                    return Boolean.TRUE.equals(mIsHeadsUpStateMethod.invoke(p));
                } catch (Throwable ignored) {
                    return false;
                }
            }
            p = p.getParent();
        }
        return false;
    }

    private static boolean matches3(int c1, int c2, int c3, int[] target) {
        return target != null && target.length == 3 && c1 == target[0] && c2 == target[1] && c3 == target[2];
    }

    private static boolean matches2(int c1, int c2, int[] target) {
        return target != null && target.length == 2 && c1 == target[0] && c2 == target[1];
    }

    private static void apply3(int[] blend, int[] mod) {
        if (mod == null || mod.length != 3) return;
        blend[0] = mod[0];
        blend[2] = mod[1];
        blend[4] = mod[2];
    }

    private static void apply2(int[] blend, int[] mod) {
        if (mod == null || mod.length != 2) return;
        blend[0] = mod[0];
        blend[2] = mod[1];
    }

    @SuppressLint("DiscouragedApi")
    private BlendPalette getOrBuildPalette(Context ctx) {
        Resources sysRes = ctx.getResources();
        boolean isNight = (sysRes.getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
            == Configuration.UI_MODE_NIGHT_YES;
        BlendPalette cached = isNight ? mNightPalette : mLightPalette;
        if (cached != null) return cached;

        synchronized (this) {
            cached = isNight ? mNightPalette : mLightPalette;
            if (cached != null) return cached;

            Resources modRes = AppsTool.getModuleRes(ctx);
            if (modRes == null) return null;
            Configuration modCfg = new Configuration(modRes.getConfiguration());
            modCfg.uiMode = (modCfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (isNight ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
            modRes.updateConfiguration(modCfg, modRes.getDisplayMetrics());

            BlendPalette built = new BlendPalette(
                readSysColors(sysRes,
                    "focus_notification_element_blend_headsUp_color_1",
                    "focus_notification_element_blend_headsUp_color_2",
                    "focus_notification_element_blend_headsUp_color_3"),
                readModColors(modRes,
                    R.color.focus_notification_element_blend_headsUp_color_1,
                    R.color.focus_notification_element_blend_headsUp_color_2,
                    R.color.focus_notification_element_blend_headsUp_color_3),
                readSysColors(sysRes,
                    "focus_notification_element_blend_shade_color_1",
                    "focus_notification_element_blend_shade_color_2",
                    "focus_notification_element_blend_shade_color_3"),
                readModColors(modRes,
                    R.color.focus_notification_element_blend_shade_color_1,
                    R.color.focus_notification_element_blend_shade_color_2,
                    R.color.focus_notification_element_blend_shade_color_3),
                readSysColors(sysRes,
                    "focus_notification_element_blend_keyguard_color_1",
                    "focus_notification_element_blend_keyguard_color_2",
                    "focus_notification_element_blend_keyguard_color_3"),
                readModColors(modRes,
                    R.color.focus_notification_element_blend_keyguard_color_1,
                    R.color.focus_notification_element_blend_keyguard_color_2,
                    R.color.focus_notification_element_blend_keyguard_color_3),
                readSysColors(sysRes,
                    "media_notification_element_blend_shade_color_1",
                    "media_notification_element_blend_shade_color_2",
                    "media_notification_element_blend_shade_color_3"),
                readModColors(modRes,
                    R.color.media_notification_element_blend_shade_color_1,
                    R.color.media_notification_element_blend_shade_color_2,
                    R.color.media_notification_element_blend_shade_color_3),
                readSysColors(sysRes,
                    "media_notification_element_blend_keyguard_color_1",
                    "media_notification_element_blend_keyguard_color_2",
                    "media_notification_element_blend_keyguard_color_3"),
                readModColors(modRes,
                    R.color.media_notification_element_blend_keyguard_color_1,
                    R.color.media_notification_element_blend_keyguard_color_2,
                    R.color.media_notification_element_blend_keyguard_color_3),
                readSysColors(sysRes,
                    "notification_element_blend_headsUp_color_1",
                    "notification_element_blend_headsUp_color_2"),
                readModColors(modRes,
                    R.color.notification_element_blend_headsUp_color_1,
                    R.color.notification_element_blend_headsUp_color_2),
                readSysColors(sysRes,
                    "notification_element_blend_shade_color_1",
                    "notification_element_blend_shade_color_2"),
                readModColors(modRes,
                    R.color.notification_element_blend_shade_color_1,
                    R.color.notification_element_blend_shade_color_2),
                readSysColors(sysRes,
                    "notification_element_blend_keyguard_color_1",
                    "notification_element_blend_keyguard_color_2"),
                readModColors(modRes,
                    R.color.notification_element_blend_keyguard_color_1,
                    R.color.notification_element_blend_keyguard_color_2)
            );
            if (isNight) {
                mNightPalette = built;
            } else {
                mLightPalette = built;
            }
            return built;
        }
    }

    @SuppressLint("DiscouragedApi")
    private static int[] readSysColors(Resources res, String... names) {
        int[] out = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            int id = res.getIdentifier(names[i], "color", "com.android.systemui");
            if (id == 0) return null;
            out[i] = res.getColor(id, null);
        }
        return out;
    }

    private static int[] readModColors(Resources modRes, int... ids) {
        int[] out = new int[ids.length];
        for (int i = 0; i < ids.length; i++) {
            out[i] = modRes.getColor(ids[i], null);
        }
        return out;
    }

    private void registerLegacyResReplacements() {
        setResReplacement("com.android.systemui", "color", "focus_notification_element_blend_headsUp_color_1", R.color.focus_notification_element_blend_headsUp_color_1);
        setResReplacement("com.android.systemui", "color", "focus_notification_element_blend_headsUp_color_2", R.color.focus_notification_element_blend_headsUp_color_2);
        setResReplacement("com.android.systemui", "color", "focus_notification_element_blend_headsUp_color_3", R.color.focus_notification_element_blend_headsUp_color_3);
        setResReplacement("com.android.systemui", "color", "focus_notification_element_blend_shade_color_1", R.color.focus_notification_element_blend_shade_color_1);
        setResReplacement("com.android.systemui", "color", "focus_notification_element_blend_shade_color_2", R.color.focus_notification_element_blend_shade_color_2);
        setResReplacement("com.android.systemui", "color", "focus_notification_element_blend_shade_color_3", R.color.focus_notification_element_blend_shade_color_3);
        setResReplacement("com.android.systemui", "color", "media_notification_element_blend_shade_color_1", R.color.media_notification_element_blend_shade_color_1);
        setResReplacement("com.android.systemui", "color", "media_notification_element_blend_shade_color_2", R.color.media_notification_element_blend_shade_color_2);
        setResReplacement("com.android.systemui", "color", "media_notification_element_blend_shade_color_3", R.color.media_notification_element_blend_shade_color_3);
        setResReplacement("com.android.systemui", "color", "notification_element_blend_headsUp_color_1", R.color.notification_element_blend_headsUp_color_1);
        setResReplacement("com.android.systemui", "color", "notification_element_blend_headsUp_color_2", R.color.notification_element_blend_headsUp_color_2);
        setResReplacement("com.android.systemui", "color", "notification_element_blend_shade_color_1", R.color.notification_element_blend_shade_color_1);
        setResReplacement("com.android.systemui", "color", "notification_element_blend_shade_color_2", R.color.notification_element_blend_shade_color_2);

        if (mAdvanced) {
            setResReplacement("com.android.systemui", "color", "focus_notification_element_blend_keyguard_color_1", R.color.focus_notification_element_blend_keyguard_color_1);
            setResReplacement("com.android.systemui", "color", "focus_notification_element_blend_keyguard_color_2", R.color.focus_notification_element_blend_keyguard_color_2);
            setResReplacement("com.android.systemui", "color", "focus_notification_element_blend_keyguard_color_3", R.color.focus_notification_element_blend_keyguard_color_3);
            setResReplacement("com.android.systemui", "color", "media_notification_element_blend_keyguard_color_1", R.color.media_notification_element_blend_keyguard_color_1);
            setResReplacement("com.android.systemui", "color", "media_notification_element_blend_keyguard_color_2", R.color.media_notification_element_blend_keyguard_color_2);
            setResReplacement("com.android.systemui", "color", "media_notification_element_blend_keyguard_color_3", R.color.media_notification_element_blend_keyguard_color_3);
            setResReplacement("com.android.systemui", "color", "notification_element_blend_keyguard_color_1", R.color.notification_element_blend_keyguard_color_1);
            setResReplacement("com.android.systemui", "color", "notification_element_blend_keyguard_color_2", R.color.notification_element_blend_keyguard_color_2);
        }
    }
}
