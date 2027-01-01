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
package com.sevtinge.hyperceiler.hooker.home;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion;
import static com.sevtinge.hyperceiler.sub.SubPickerActivity.INPUT_MODE;

import android.content.Intent;
import android.os.Bundle;

import androidx.preference.Preference;
import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceTypeUtils;
import com.sevtinge.hyperceiler.prefs.RecommendPreference;
import com.sevtinge.hyperceiler.sub.SubPickerActivity;

public class HomeTitleSettings extends DashboardFragment {

    SwitchPreference mDisableHideTheme;
    Preference mIconTitleCustomization;
    RecommendPreference mRecommend;

    @Override
    public int getPreferenceScreenResId() {
        if (isMoreHyperOSVersion(3f)) return R.xml.home_title_new;
        return R.xml.home_title;
    }

    private void resetDisabledIconSwitch(String key) {
        if (HomeOS4AdaptationGate.isTitleKeyAdapted(key)) return;
        SwitchPreference toggle = findPreference(key);
        if (toggle != null && toggle.isChecked()) toggle.setChecked(false);
    }

    @Override
    public void initPrefs() {
        // OS4 手机桌面未接入旧图标配色规则。只关闭适配表明确禁用的开关，保留用户选色。
        if (isHyperOSVersion(4f) && !isPad() && !DeviceTypeUtils.isFoldable()) {
            resetDisabledIconSwitch("prefs_key_home_other_icon_mono_chrome");
            resetDisabledIconSwitch("prefs_key_home_other_icon_monet_color");
            resetDisabledIconSwitch("prefs_key_home_other_use_edit_color");
        }
        mDisableHideTheme = findPreference("prefs_key_home_title_disable_hide_theme");

        mIconTitleCustomization = findPreference("prefs_key_home_title_title_icontitlecustomization");
        mIconTitleCustomization.setOnPreferenceClickListener(preference -> {
            Intent intent = new Intent(getActivity(), SubPickerActivity.class);
            intent.putExtra("mode", INPUT_MODE);
            intent.putExtra("key", preference.getKey());
            startActivity(intent);
            return true;
        });

        if (isHyperOSVersion(4f)) {
            mDisableHideTheme.setVisible(isPad());
        } else {
            setPreVisible(mDisableHideTheme, isPad());
        }

        SwitchPreference titleColorOverride = findPreference("prefs_key_home_title_title_color_enable");
        if (titleColorOverride != null) {
            titleColorOverride.setVisible(isHyperOSVersion(4f));
            if (isHyperOSVersion(4f)) {
                var prefs = getSharedPreferences();
                if (!prefs.contains(titleColorOverride.getKey())) {
                    titleColorOverride.setChecked(prefs.getInt("prefs_key_home_title_title_color", -1) != -1);
                }
                findPreference("prefs_key_home_title_title_color").setDependency(titleColorOverride.getKey());
            }
        }

        // Only OS4 uses the native icon scale controls. Keep OS2/OS3 values and UI intact.
        if (isHyperOSVersion(4f)) {
            replaceIconSizeForOS4();
        }

        Bundle args1 = new Bundle();
        Bundle args2 = new Bundle();
        mRecommend = new RecommendPreference(requireContext());
        getPreferenceScreen().addPreference(mRecommend);

        args2.putString(":settings:fragment_args_key", "prefs_key_home_other_all_hide_app_activity");
        mRecommend.addRecommendView(getString(R.string.home_other_app_icon_hide),
            null,
            HomeOtherSettings.class,
            args2,
            R.string.home_other
        );

        if (!isMoreHyperOSVersion(3f)) {
            args1.putString(":settings:fragment_args_key", "prefs_key_home_other_shortcut_background_blur");
            mRecommend.addRecommendView(getString(R.string.home_other_shortcut_background_blur),
                null,
                HomeOtherSettings.class,
                args1,
                R.string.home_other
            );
        }

        HomeOS4AdaptationGate.apply(getPreferenceScreen(), getPreferenceScreenResId());
    }

    /** Relocate the existing native keys, without rewriting either generation's saved values. */
    private void replaceIconSizeForOS4() {
        findPreference("prefs_key_home_title_icon_size_enable").setVisible(false);
        findPreference("prefs_key_home_title_icon_size").setVisible(false);
        findPreference("prefs_key_home_layout_icon_scale_enable").setVisible(true);
        findPreference("prefs_key_home_layout_icon_scale").setVisible(true);
        findPreference("prefs_key_home_layout_small_folder_scale_enable").setVisible(true);
        findPreference("prefs_key_home_layout_small_folder_scale").setVisible(true);
        findPreference("prefs_key_home_layout_big_folder_scale_enable").setVisible(true);
        findPreference("prefs_key_home_layout_big_folder_scale").setVisible(true);
        findPreference("prefs_key_home_layout_medium_folder_horizontal_scale_enable").setVisible(true);
        findPreference("prefs_key_home_layout_medium_folder_horizontal_scale").setVisible(true);
        findPreference("prefs_key_home_layout_medium_folder_vertical_scale_enable").setVisible(true);
        findPreference("prefs_key_home_layout_medium_folder_vertical_scale").setVisible(true);
        findPreference("prefs_key_home_layout_widget_scale_enable").setVisible(true);
        findPreference("prefs_key_home_layout_widget_scale").setVisible(true);

    }
}
