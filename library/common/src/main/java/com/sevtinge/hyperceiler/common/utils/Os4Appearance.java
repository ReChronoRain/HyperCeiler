package com.sevtinge.hyperceiler.common.utils;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.Resources;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.StyleRes;

import com.sevtinge.hyperceiler.common.R;

/** Applies the app's OS4 appearance before MIUIX creates any views. */
public final class Os4Appearance {
    private Os4Appearance() {}

    public static void register(Application application) {
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityPreCreated(Activity activity, Bundle savedInstanceState) {
                apply(activity, true);
            }

            @Override public void onActivityCreated(Activity activity, Bundle state) {
                if (GlassPopupBridge.isAvailable() && activity.getWindow() != null) {
                    activity.getWindow().getDecorView().post(() -> {
                        GlassPopupBridge.bindBackButton(activity);
                        GlassPopupBridge.bindToolbarActions(activity);
                    });
                }
            }
            @Override public void onActivityStarted(Activity activity) {}
            @Override public void onActivityResumed(Activity activity) {}
            @Override public void onActivityPaused(Activity activity) {}
            @Override public void onActivityStopped(Activity activity) {}
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
            @Override public void onActivityDestroyed(Activity activity) {}
        });
    }

    public static boolean isActive(Context context) {
        return hasFlag(context.getTheme(), R.attr.hcOs4Appearance);
    }

    @StyleRes
    public static int select(Context context, @StyleRes int original, @StyleRes int os4) {
        return isActive(context) ? os4 : original;
    }

    public static void apply(Activity activity, boolean useDefaultPreferenceTheme) {
        Resources.Theme theme = activity.getTheme();
        boolean opaque = !hasFlag(theme, android.R.attr.windowIsTranslucent)
            && !hasFlag(theme, android.R.attr.windowIsFloating);
        theme.applyStyle(R.style.HyperCeilerOs4Appearance, true);
        if (opaque) {
            theme.applyStyle(R.style.HyperCeilerOs4WindowSurface, true);
        }
        if (useDefaultPreferenceTheme) {
            theme.applyStyle(R.style.HyperCeilerOs4PreferenceTheme, true);
        }
    }

    public static void styleBottomSheet(View panel) {
        if (!isActive(panel.getContext())) return;

        int start = panel.getPaddingStart();
        int top = panel.getPaddingTop();
        int end = panel.getPaddingEnd();
        int bottom = panel.getPaddingBottom();
        panel.setBackgroundResource(R.drawable.hc_os4_sheet);
        panel.setPaddingRelative(start, top, end, bottom);
    }

    private static boolean hasFlag(Resources.Theme theme, int attribute) {
        TypedValue value = new TypedValue();
        return theme.resolveAttribute(attribute, value, true)
            && value.type == TypedValue.TYPE_INT_BOOLEAN && value.data != 0;
    }
}
