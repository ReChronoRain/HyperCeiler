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
package com.sevtinge.hyperceiler.hooker.framework;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion;
import static com.sevtinge.hyperceiler.sub.SubPickerActivity.APP_OPEN_MODE;
import static com.sevtinge.hyperceiler.sub.SubPickerActivity.LAUNCHER_MODE;
import static com.sevtinge.hyperceiler.sub.SubPickerActivity.PROCESS_TEXT_MODE;

import android.content.Intent;
import android.content.res.Resources;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;

import androidx.preference.Preference;
import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceTypeUtils;
import com.sevtinge.hyperceiler.prefs.RecommendPreference;
import com.sevtinge.hyperceiler.sub.SubPickerActivity;

public class OtherSettings extends DashboardFragment {

    Preference mCleanShareApps;
    Preference mCleanOpenApps;
    Preference mCleanProcessTextApps;
    Preference mAutoStart;
    Preference mClipboardWhitelistApps;
    SwitchPreference mVerifyDisable;
    RecommendPreference mRecommend;
    Handler handler;

    private static final String QUICK_SCREENSHOT = "prefs_key_system_framework_quick_screenshot";

    public static boolean isHiddenQuickScreenshot(String key) {
        if (!QUICK_SCREENSHOT.equals(key)) return false;
        try {
            return isHyperOSVersion(4f) && !isPad() && !DeviceTypeUtils.isFoldable() && nativeQuickScreenshot();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    private static boolean nativeQuickScreenshot() throws ReflectiveOperationException {
        if (Build.VERSION.SDK_INT != 37) return false;
        Resources system = Resources.getSystem();
        int id = system.getIdentifier("config_screenshotChordKeyTimeout", "integer", "android");
        if (id == 0 || system.getInteger(id) != 0) return false;

        // 组合键等待时间可被系统配置覆盖。仅使用系统默认值或明确的零值，读取异常时保留入口。
        Object delay = Class.forName("android.provider.DeviceConfig")
            .getMethod("getProperty", String.class, String.class)
            .invoke(null, "systemui", "screenshot_keychord_delay");
        return delay == null || "0".equals(delay);
    }

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.framework_other;
    }

    @Override
    public void initPrefs() {
        // 仅在系统组合键本身无需等待时隐藏重复入口，不改动保存的偏好。
        if (isHiddenQuickScreenshot(QUICK_SCREENSHOT)) {
            setPreVisible(findPreference(QUICK_SCREENSHOT), false);
        }

        mCleanShareApps = findPreference("prefs_key_system_framework_clean_share_apps");
        mCleanOpenApps = findPreference("prefs_key_system_framework_clean_open_apps");
        mCleanProcessTextApps = findPreference("prefs_key_system_framework_clean_process_text_apps");
        mAutoStart = findPreference("prefs_key_system_framework_auto_start_apps");
        mClipboardWhitelistApps = findPreference("prefs_key_system_framework_clipboard_whitelist_apps");
        mVerifyDisable = findPreference("prefs_key_system_framework_disable_verify_can_ve_disabled");

        mAutoStart.setOnPreferenceClickListener(preference -> {
            Intent intent = new Intent(getActivity(), SubPickerActivity.class);
            intent.putExtra("mode", LAUNCHER_MODE);
            intent.putExtra("key", preference.getKey());
            startActivity(intent);
            return true;
        });

        mCleanShareApps.setOnPreferenceClickListener(preference -> {
            Intent intent = new Intent(getActivity(), SubPickerActivity.class);
            intent.putExtra("mode", APP_OPEN_MODE);
            intent.putExtra("key", preference.getKey());
            startActivity(intent);
            return true;
        });

        mCleanOpenApps.setOnPreferenceClickListener(preference -> {
            Intent intent = new Intent(getActivity(), SubPickerActivity.class);
            intent.putExtra("mode", APP_OPEN_MODE);
            intent.putExtra("key", preference.getKey());
            startActivity(intent);
            return true;
        });

        mCleanProcessTextApps.setOnPreferenceClickListener(preference -> {
            Intent intent = new Intent(getActivity(), SubPickerActivity.class);
            intent.putExtra("mode", PROCESS_TEXT_MODE);
            intent.putExtra("key", preference.getKey());
            startActivity(intent);
            return true;
        });

        mClipboardWhitelistApps.setOnPreferenceClickListener(preference -> {
            Intent intent = new Intent(getActivity(), SubPickerActivity.class);
            intent.putExtra("mode", LAUNCHER_MODE);
            intent.putExtra("key", preference.getKey());
            startActivity(intent);
            return true;
        });
        handler = new Handler(requireContext().getMainLooper());

        Bundle args1 = new Bundle();
        mRecommend = new RecommendPreference(getContext());
        getPreferenceScreen().addPreference(mRecommend);

        args1.putString(":settings:fragment_args_key", "prefs_key_system_ui_display_use_aosp_screenshot_enable");
        mRecommend.addRecommendView(getString(R.string.system_ui_display_use_aosp_screenshot),
                null,
                DisplaySettings.class,
                args1,
                R.string.system_framework_display_title
        );
    }
}
