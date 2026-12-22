package com.sevtinge.hyperceiler.about.utils;

import android.content.Context;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;

import com.sevtinge.hyperceiler.BuildConfig;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import fan.core.utils.MiuiBlurUtils;
import fan.core.utils.SystemProperties;
import fan.internal.utils.LiteUtils;
import fan.internal.utils.ReflectUtils;
import fan.os.Build;
import fan.os.DeviceHelper;

public class AboutUtils {

    public static boolean isBlurEnabled(Context context) {
        return !isLiteOrLowDevice() && MiuiBlurUtils.isEnable() &&
                !LiteUtils.isCommonLiteStrategy() && MiuiBlurUtils.isEffectEnable(context);
    }

    public static boolean isDarkMode(Context context) {
        return (context.getResources().getConfiguration().uiMode & 48) == 32;
    }

    public static boolean isLiteOrLowDevice() {
        return isLowEndDevice() || isCpuOrGpuLowLevel();
    }

    public static boolean isLowEndDevice() {
        return false;
    }

    public static boolean isCpuOrGpuLowLevel() {
        return false;
    }

    public static boolean isPadDevice() {
        return Build.IS_TABLET;
    }

    public static boolean isSplitTabletDevice() {
        return Build.IS_TABLET;
    }

    public static boolean isSplitTablet(Context context) {
        if (isSplitTabletDevice()) {
            return true;
        }
        return isFoldDevice() && isScreenLayoutLarge(context);
    }

    public static boolean isScreenLayoutLarge(Context context) {
        if (context == null) {
            return false;
        }
        return DeviceHelper.isWideScreen(context);
    }

    public static boolean isFoldDevice() {
        return DeviceHelper.isFoldable();
    }

    public static boolean isLandScape(Context context) {
        return context.getResources().getConfiguration().orientation == 2;
    }

    public static String getUpdateInfo(Context context) {
        return "";
    }

    public static String getAppVersionInCard() {
        String versionName = BuildConfig.VERSION_NAME + " | " + BuildConfig.BUILD_TYPE;
        if (!TextUtils.isEmpty(versionName)) {
            return versionName;
        }
        return null;
    }

    public static String getOsVersionCode() {
        String str = SystemProperties.get("ro.mi.os.version.incremental", "");
        return (TextUtils.isEmpty(str) || !str.startsWith("OS") || str.length() <= 2) ? str : str.substring(2);
    }

    public static String getOsVersionIncremental() {
        return SystemProperties.get("ro.mi.os.version.incremental", android.os.Build.VERSION.INCREMENTAL);
    }

    public static String getMiuiBetaVersionInCard(Context context, String str) {
        return "";
    }


    public static int dp2px(Context context, float f) {
        return (int) ((f * context.getResources().getDisplayMetrics().density) + 0.5f);
    }
}
