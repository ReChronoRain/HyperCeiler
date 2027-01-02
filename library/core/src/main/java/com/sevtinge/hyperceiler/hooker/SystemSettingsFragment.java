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
package com.sevtinge.hyperceiler.hooker;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad;
import static com.sevtinge.hyperceiler.sub.SubPickerActivity.ALL_APPS_MODE;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.os.Bundle;
import android.widget.SeekBar;

import androidx.preference.Preference;
import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.prefs.RecommendPreference;
import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.libhook.rules.systemsettings.DeveloperEntry;
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper;
import com.sevtinge.hyperceiler.libhook.utils.api.ToastHelper;
import com.sevtinge.hyperceiler.common.log.AndroidLog;
import com.sevtinge.hyperceiler.common.utils.ShellUtils;
import com.sevtinge.hyperceiler.sub.SubPickerActivity;

import fan.preference.SeekBarPreferenceCompat;

public class SystemSettingsFragment extends DashboardFragment {
    private SwitchPreference mDeveloperEntry;
    private boolean mClosingEntry;
    SwitchPreference mUiMode;
    RecommendPreference mRecommend;

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.system_settings;
    }

    @Override
    public void initPrefs() {
        mUiMode = findPreference("prefs_key_system_settings_unlock_ui_mode");

        mUiMode.setVisible(isPad());

        mDeveloperEntry = findPreference("prefs_key_system_settings_close_developer_entry");
        if (mDeveloperEntry != null) {
            mDeveloperEntry.setVisible(DeviceHelper.System.isMoreHyperOSVersion(4f));
            mDeveloperEntry.setOnPreferenceChangeListener(this::changeDeveloperEntry);
            refreshDeveloperEntry();
        }

        Preference accessibilityWhitelist = findPreference("prefs_key_system_settings_permission_accessibility_whitelist");
        if (accessibilityWhitelist != null) {
            accessibilityWhitelist.setOnPreferenceClickListener(preference -> {
                Intent intent = new Intent(getActivity(), SubPickerActivity.class);
                intent.putExtra("mode", ALL_APPS_MODE);
                intent.putExtra("key", preference.getKey());
                startActivity(intent);
                return true;
            });
        }

        Bundle args1 = new Bundle();
        mRecommend = new RecommendPreference(requireContext());
        getPreferenceScreen().addPreference(mRecommend);

        args1.putString(":settings:fragment_args_key", "prefs_key_mi_settings_show_fps");
        args1.putInt(":settings:fragment_resId", R.xml.mi_settings);
        mRecommend.addRecommendView(getString(R.string.mi_settings_show_fps),
                null,
                DashboardFragment.class,
                args1,
                R.string.mi_settings
        );

        animationScale();
    }

    public void animationScale() {
        SeekBarPreferenceCompat seekBarPreferenceWn = findPreference("prefs_key_system_settings_window_animation_scale");
        setOnSeekBarChangeListener(seekBarPreferenceWn, "window_animation_scale");

        SeekBarPreferenceCompat seekBarPreferenceTr = findPreference("prefs_key_system_settings_transition_animation_scale");
        setOnSeekBarChangeListener(seekBarPreferenceTr, "transition_animation_scale");

        SeekBarPreferenceCompat seekBarPreferenceAn = findPreference("prefs_key_system_settings_animator_duration_scale");
        setOnSeekBarChangeListener(seekBarPreferenceAn, "animator_duration_scale");
    }

    // 入口由系统维护。打开页面及从系统设置返回时，均重新读取，禁止偏好恢复或备份覆盖系统状态。
    @Override
    public void onResume() {
        super.onResume();
        refreshDeveloperEntry();
    }

    private void refreshDeveloperEntry() {
        if (mDeveloperEntry == null || !isAdded()) return;
        int enabled = Settings.Global.getInt(requireContext().getContentResolver(),
                Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, -1);
        mDeveloperEntry.setEnabled(!mClosingEntry && (enabled == 0 || enabled == 1));
        mDeveloperEntry.setChecked(enabled == 0);
        mDeveloperEntry.setSummary(enabled < 0 ? R.string.system_settings_developer_entry_unknown
                : R.string.system_settings_developer_entry_summary);
    }

    private boolean changeDeveloperEntry(Preference preference, Object value) {
        // 关闭开关不反向开启系统开发者模式，重新进入页面后仍以系统值为准。
        if (!Boolean.TRUE.equals(value)) return true;
        if (mClosingEntry) return false;
        Context context = requireContext().getApplicationContext();
        mClosingEntry = true;
        preference.setEnabled(false);
        new Thread(() -> {
            closeDeveloperEntry(context);
            context.getMainExecutor().execute(() -> {
                mClosingEntry = false;
                if (!isAdded() || getView() == null) return;
                refreshDeveloperEntry();
                if (!mDeveloperEntry.isChecked()) {
                    ToastHelper.makeText(context, getString(R.string.system_settings_developer_entry_failed));
                }
            });
        }, "HC-DeveloperEntry").start();
        return false;
    }

    private static void closeDeveloperEntry(Context context) {
        // 仅操作入口，不点系统开发者选项总开关，不改 USB 调试、无线调试或其他调试配置。
        ContentResolver resolver = context.getContentResolver();
        String key = Settings.Global.DEVELOPMENT_SETTINGS_ENABLED;
        if (Settings.Global.getInt(resolver, key, -1) != 1) return;
        String marker = DeveloperEntry.FIVE_TAPS;
        try {
            if (context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
                    == PackageManager.PERMISSION_GRANTED) {
                if (Settings.Secure.putInt(resolver, marker, 1) && !Settings.Global.putInt(resolver, key, 0)) {
                    Settings.Secure.putString(resolver, marker, null);
                }
            } else {
                ShellUtils.rootExecCmd("settings put secure " + marker + " 1 && settings put global " + key
                        + " 0 || settings delete secure " + marker);
            }
        } catch (RuntimeException e) {
            AndroidLog.e("DeveloperEntry", "无法关闭开发者选项入口", e);
        }
    }

    public void setOnSeekBarChangeListener(SeekBarPreferenceCompat mySeekBarPreference, String name) {
        mySeekBarPreference.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private int lastProgress = 0;

            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                lastProgress = progress;
                // 如果不是用户手动滑动（如通过对话框改变数值），也立即设置
                if (!fromUser) {
                    setAnimator(lastProgress, name);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                setAnimator(lastProgress, name);
            }
        });
    }

    public void setAnimator(int i, String name) {
        float mFloat = ((float) i) / 100;
        try {
            // Settings.Global.putFloat(requireContext().getContentResolver(), name, mFloat);
            ShellUtils.rootExecCmd("settings put global " + name + " " + mFloat);
            AndroidLog.i("setAnimator", "set: " + name + " float: " + mFloat + " success");
        } catch (Throwable e) {
            ToastHelper.makeText(getContext(), getString(R.string.system_settings_set_failed_toast, name, String.valueOf(mFloat)));
            AndroidLog.e("setAnimator", "set: " + name + " float: " + mFloat, e);
        }
    }
}
