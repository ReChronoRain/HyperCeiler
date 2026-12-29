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
        mDisableInfinitymodeGesture = findPreference("prefs_key_system_ui_disable_infinitymode_gesture");
        mVolume = findPreference("prefs_key_system_ui_disable_volume");
        mPower = findPreference("prefs_key_system_ui_disable_power");
        mFuckSG = findPreference("prefs_key_system_ui_move_log_to_miui");
        mCollpasedColumnPress = findPreference("prefs_key_system_ui_volume_collpased_column_press");

        mPctStyle = findPreference("prefs_key_system_ui_others_pct_style");
        mBrightness1 = findPreference("prefs_key_system_ui_control_center_qs_brightness_top_value_show");
        mVolume1 = findPreference("prefs_key_system_ui_control_center_qs_volume_top_value_show");
        mBrightness2 = findPreference("prefs_key_system_showpct_title");
        mVolume2 = findPreference("prefs_key_system_cc_volume_showpct_title");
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

        // 以当前下拉框载入的值为准，重建页面时无需另读一次配置。
        setStyleMode(mPctStyle.getValue());
        mPctStyle.setOnPreferenceChangeListener(this);

        boolean nativeDialogs = isHyperOSVersion(4f) && android.os.Build.VERSION.SDK_INT == 37;
        bindDialog(mVolume, "miui.systemui.volume.VolumeDialogPlugin", nativeDialogs);
        bindDialog(mPower, "miui.systemui.globalactions.GlobalActionsPlugin", nativeDialogs);
    }

    @Override
    public boolean onPreferenceChange(@NonNull Preference preference, Object o) {
        if (preference == mPctStyle) {
            if (!(o instanceof String mode)) return false;
            setStyleMode(mode);
        }
        return true;
    }

    private void setStyleMode(String mode) {
        boolean first = "1".equals(mode);
        boolean second = "2".equals(mode);
        mBrightness1.setVisible(first);
        mVolume1.setVisible(first);
        mBrightness2.setVisible(second);
        mVolume2.setVisible(second);
        mShowPctTop.setVisible(second);
        mShowPctBlur.setVisible(second);
    }

    private void bindDialog(SwitchPreference toggle, String className, boolean nativeDialogs) {
        if (!nativeDialogs) {
            toggle.setOnPreferenceChangeListener(generateListener(new ComponentName("miui.systemui.plugin", className)));
        } else if (toggle.isChecked()) {
            // Only an older install may have explicitly disabled the component.
            // Query once at opt-out, never on page load. Keep the listener on failure.
            toggle.setOnPreferenceChangeListener((preference, value) -> {
                if (Boolean.TRUE.equals(value)) return true;
                ComponentName plugin = new ComponentName("miui.systemui.plugin", className);
                if (!restoreLegacyPlugin(preference, plugin)) return false;
                toggle.setOnPreferenceChangeListener(null);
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
            // Unknown or inaccessible component. Keep the ROM's package state.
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
