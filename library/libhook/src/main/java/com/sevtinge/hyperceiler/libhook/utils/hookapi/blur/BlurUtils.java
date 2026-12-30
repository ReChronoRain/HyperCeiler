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
package com.sevtinge.hyperceiler.libhook.utils.hookapi.blur;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.View;

import androidx.annotation.NonNull;

import com.sevtinge.hyperceiler.common.log.AndroidLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils;

import io.github.lingqiqi5211.ezhooktool.core.MemberNotFoundException;
import io.github.lingqiqi5211.ezhooktool.core.java.Methods;

public class BlurUtils {
    private Object mViewRootImpl;
    private Drawable mBlurDrawable;

    private boolean isEnable;

    private int mColor;
    private int mCornerRadius;

    private int mBlurRadius;
    private boolean isBlurEnable;

    public BlurUtils(View view) {
        this(view, "");
    }

    public BlurUtils(View view, String key) {
        this(view, key, true);
    }

    private BlurUtils(View view, String key, boolean listen) {
        setKey(view.getContext(), key);
        if (listen && isEnable) setBlurView(view);
    }

    public record PanelStyle(Drawable background, int radius) {}

    public static PanelStyle createPanelStyle(View panel, String key) {
        BlurUtils style = new BlurUtils(panel, key, false);
        if (!style.isEnable) return null;
        Object root = style.isBlurEnable ? Methods.callMethod(panel, "getViewRootImpl") : null;
        if (style.isBlurEnable && root == null) return null;
        Drawable background = style.createBackgroundDrawable(root, style.isBlurEnable, style.mColor,
            style.mCornerRadius, style.mBlurRadius);
        return background == null ? null : new PanelStyle(background, style.mCornerRadius);
    }

    public void setBlurView(View view) {
        setOnAttachStateChangeListener(view);
    }

    public void setBlurEnable(boolean blurEnable) {
        isBlurEnable = blurEnable;
    }

    public static Drawable createBlurDrawable(View view, int blurRadius, int cornerRadius) {
        return createBlurDrawable(view, blurRadius, cornerRadius, -1);
    }

    public static Drawable createBlurDrawable(View view, int blurRadius, int cornerRadius, int color) {
        try {
            Object mViewRootImpl = Methods.callMethod(view, "getViewRootImpl");
            if (mViewRootImpl == null) return null;
            Drawable blurDrawable = (Drawable) Methods.callMethod(mViewRootImpl, "createBackgroundBlurDrawable");
            Methods.callMethod(blurDrawable, "setBlurRadius", blurRadius);
            Methods.callMethod(blurDrawable, "setCornerRadius", cornerRadius);
            if (color != -1) Methods.callMethod(blurDrawable, "setColor", color);
            return blurDrawable;
        } catch (Throwable e) {
            AndroidLog.e("createBlurDrawable", "Create BlurDrawable Error" + e);
            return null;
        }
    }

    public static boolean isBlurDrawable(Drawable drawable) {
        // 不够严谨，可以用
        if (drawable == null) {
            return false;
        }
        String drawableClassName = drawable.getClass().getName();
        return drawableClassName.contains("BackgroundBlurDrawable");
    }

    public void setKey(Context context, String key) {
        if (TextUtils.isEmpty(key)) {
            isEnable = false;
            isBlurEnable = false;
            mBlurRadius = 60;
            mColor = 2113929215;
            mCornerRadius = DisplayUtils.dp2px(context, 90);
            return;
        }
        isEnable = PrefsBridge.getBoolean(key + "_custom_enable");
        isBlurEnable = PrefsBridge.getBoolean(key + "_blur_enabled");
        mBlurRadius = PrefsBridge.getInt(key + "_blur_radius", 60);
        // 颜色值已包含透明度，普通背景和模糊背景共用同一份颜色。
        mColor = PrefsBridge.getInt(key + "_color", 2113929215);
        mCornerRadius = DisplayUtils.dp2px(context, PrefsBridge.getInt(key + "_corner_radius", 18));
    }

    private void setOnAttachStateChangeListener(View view) {
        View.OnAttachStateChangeListener listener = new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(@NonNull View v) {
                mViewRootImpl = Methods.callMethod(v, "getViewRootImpl");
                mBlurDrawable = createBackgroundDrawable(mViewRootImpl, isBlurEnable, mColor, mCornerRadius, mBlurRadius);
                v.setBackground(mBlurDrawable);
            }

            @Override
            public void onViewDetachedFromWindow(@NonNull View v) {
                v.setBackground(null);
            }
        };
        view.addOnAttachStateChangeListener(listener);
        BaseHook.registerHotReloadCleanup(() -> view.removeOnAttachStateChangeListener(listener));
    }

    private Drawable createBackgroundDrawable(Object viewRootImpl, boolean isBlurEnable, int color, int cornerRadius, int blurRadius) {
        Drawable mBackgroundDrawable;
        if (isBlurEnable) {
            mBackgroundDrawable = (Drawable) Methods.callMethod(viewRootImpl, "createBackgroundBlurDrawable");
            setColor(mBackgroundDrawable, color);
            setCornerRadius(mBackgroundDrawable, cornerRadius);
            setBlurRadius(mBackgroundDrawable, blurRadius);
        } else {
            mBackgroundDrawable = createGradientDrawable(color, cornerRadius);
        }
        return mBackgroundDrawable;
    }

    private GradientDrawable createGradientDrawable(int color, int cornerRadius) {

        int mColorAlpha = (color & 0xff000000) >> 24;
        int mColorRed = (color & 0x00ff0000) >> 16;
        int mColorGreen = (color & 0x0000ff00) >> 8;
        int mColorBlue = (color & 0x000000ff);

        GradientDrawable mBackgroundDrawable = new GradientDrawable();
        mBackgroundDrawable.setShape(GradientDrawable.RECTANGLE);
        mBackgroundDrawable.setColor(Color.argb(mColorAlpha, mColorRed, mColorGreen, mColorBlue));
        mBackgroundDrawable.setCornerRadius(cornerRadius);
        return mBackgroundDrawable;
    }

    public void setColor(Drawable drawable, int color) {
        int mColorAlpha = (color & 0xff000000) >> 24;
        int mColorRed = (color & 0x00ff0000) >> 16;
        int mColorGreen = (color & 0x0000ff00) >> 8;
        int mColorBlue = (color & 0x000000ff);
        Methods.callMethod(drawable, "setColor", Color.argb(mColorAlpha, mColorRed, mColorGreen, mColorBlue));
    }

    public void setCornerRadius(Drawable drawable, int cornerRadius) {
        applyCornerRadius(drawable, cornerRadius);
    }

    private static void applyCornerRadius(Drawable drawable, int pixels) {
        // 优先传入浮点像素，旧版仅支持整数时再回退。
        try {
            Methods.callMethod(drawable, "setCornerRadius", (float) pixels);
        } catch (MemberNotFoundException noFloatSetter) {
            Methods.callMethod(drawable, "setCornerRadius", pixels);
        }
    }

    public void setBlurRadius(Drawable drawable, int blurRadius) {
        Methods.callMethod(drawable, "setBlurRadius", blurRadius);
    }
}
