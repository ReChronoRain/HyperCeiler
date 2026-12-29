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
package com.sevtinge.hyperceiler.hooker.systemui;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreSmallVersion;

import android.content.ComponentName;
import android.content.pm.PackageManager;

import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.common.utils.shell.ShellPackageManager;
import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.libhook.utils.api.ToastHelper;

import fan.preference.DropDownPreference;
import fan.preference.SeekBarPreferenceCompat;

public class OtherSettings extends DashboardFragment
        implements Preference.OnPreferenceChangeListener{
    SwitchPreference mDisableInfinitymodeGesture;
    SwitchPreference mVolume;
    SwitchPreference mPower;
    SwitchPreference mFuckSG;
    SwitchPreference mCollpasedColumnPress;
    // 数据显示
    DropDownPreference mPctStyle;
    SwitchPreference mBrightness1;
    SwitchPreference mVolume1;
    SwitchPreference mBrightness2;
    SwitchPreference mVolume2;
    SeekBarPreferenceCompat mShowPctTop;
    SwitchPreference mShowPctBlur;

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.system_ui_other;
    }

    @Override
    public void initPrefs() {
        int mPct = PrefsBridge.getStringAsInt("prefs_key_system_ui_others_pct_style", 0);

        mDisableInfinitymodeGesture = findPreference("prefs_key_system_ui_disable_infinitymode_gesture");
        mVolume = findPreference("prefs_key_system_ui_disable_volume");
        mPower = findPreference("prefs_key_system_ui_disable_power");
        mFuckSG = findPreference("prefs_key_system_ui_move_log_to_miui");
        mCollpasedColumnPress = findPreference("prefs_key_system_ui_volume_collpased_column_press");

        mPctStyle = findPreference("prefs_key_system_ui_others_pct_style");
        mBrightness1 = findPreference("prefs_key_system_ui_control_center_qs_brightness_top_value_show");
        mVolume1 = findPreference("prefs_key_system_ui_control_center_qs_volume_top_value_show");
        mBrightness2 = findPreference("prefs_key_system_cc_volume_showpct_title");
        mVolume2 = findPreference("prefs_key_system_showpct_title");
        mShowPctTop = findPreference("prefs_key_system_ui_others_showpct_top");
        mShowPctBlur = findPreference("prefs_key_system_showpct_use_blur");

        mDisableInfinitymodeGesture.setVisible(isPad());

        if (isMoreSmallVersion(200, 2f)) {
            setFuncHint(mFuckSG, 2);
        }
        if (isHyperOSVersion(2f) && isMoreAndroidVersion(36)) {
            setFuncHint(mVolume, 1);
            setFuncHint(mPower, 1);
        }

        setStyleMode(mPct);
        mPctStyle.setOnPreferenceChangeListener(this);

        bindVolumeDialog();

        mPower.setOnPreferenceChangeListener(generateListener(
            new ComponentName(
                "miui.systemui.plugin",
                "miui.systemui.globalactions.GlobalActionsPlugin"
            )
        ));
    }

    @Override
    public boolean onPreferenceChange(@NonNull Preference preference, Object o) {
        if (preference == mPctStyle) {
            setStyleMode(Integer.parseInt((String) o));
        }
        return true;
    }

    private void setStyleMode(int mode) {
        mBrightness1.setVisible(mode == 1);
        mVolume1.setVisible(mode == 1);
        mBrightness2.setVisible(mode == 2);
        mVolume2.setVisible(mode == 2);
        mShowPctTop.setVisible(mode == 2);
        mShowPctBlur.setVisible(mode == 2);
    }

    private void bindVolumeDialog() {
        boolean nativeDialogs = isHyperOSVersion(4f) && android.os.Build.VERSION.SDK_INT == 37;
        String className = "miui.systemui.volume.VolumeDialogPlugin";
        if (!nativeDialogs) {
            mVolume.setOnPreferenceChangeListener(generateListener(new ComponentName("miui.systemui.plugin", className)));
        } else if (mVolume.isChecked()) {
            // 旧版可能禁用了插件。只在首次关闭时检查，恢复失败时允许重试。
            mVolume.setOnPreferenceChangeListener((preference, value) -> {
                if (Boolean.TRUE.equals(value)) return true;
                ComponentName plugin = new ComponentName("miui.systemui.plugin", className);
                if (!restoreLegacyPlugin(preference, plugin)) return false;
                mVolume.setOnPreferenceChangeListener(null);
                return true;
            });
        }
    }

    private boolean restoreLegacyPlugin(Preference preference, ComponentName plugin) {
        try {
            if (requireContext().getPackageManager().getComponentEnabledSetting(plugin)
                != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                return true;
            }
        } catch (IllegalArgumentException | SecurityException ignored) {
            // 无法读取组件时保持系统原有状态。
            return true;
        }
        return generateListener(plugin).onPreferenceChange(preference, false);
    }

    private Preference.OnPreferenceChangeListener generateListener(ComponentName componentName) {
        return (preference, o) -> {
            boolean value = (boolean) o;
            boolean result = true;

            try {
                PackageManager packageManager = requireContext().getPackageManager();
                if (value) {
                    packageManager.setComponentEnabledSetting(componentName,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    );
                } else {
                    packageManager.setComponentEnabledSetting(componentName,
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP
                    );
                }
            } catch (Exception e) {
                result = ShellPackageManager.enableOrDisable(componentName, !value);
            } finally {
                if (!result) {
                    ToastHelper.makeText(
                        requireContext(),
                        getString(R.string.preference_enable_failed, preference.getTitle())
                    );
                }
            }

            return result;
        };
    }
}
