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

import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;

public class MiShareFragment extends DashboardFragment {

    SwitchPreference mMiShareNotAuto;
    SwitchPreference mAddAlwaysOption;
    private boolean mUpdatingMutualExclusion;

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.mishare;
    }

    @Override
    public void initPrefs() {
        mMiShareNotAuto = findPreference("prefs_key_disable_mishare_auto_off");
        mAddAlwaysOption = findPreference("prefs_key_mishare_add_always_option");
        if (mMiShareNotAuto == null || mAddAlwaysOption == null) return;

        // 两个开关互斥：开启一个时，另一个自动关闭并置灰；只有两者都关闭时才恢复可用。
        mMiShareNotAuto.setOnPreferenceChangeListener((preference, newValue) -> {
            if (mUpdatingMutualExclusion) return true;
            boolean enabled = Boolean.TRUE.equals(newValue);
            mUpdatingMutualExclusion = true;
            try {
                if (enabled) {
                    mAddAlwaysOption.setChecked(false);
                    mAddAlwaysOption.setEnabled(false);
                } else {
                    mAddAlwaysOption.setEnabled(true);
                }
            } finally {
                mUpdatingMutualExclusion = false;
            }
            return true;
        });

        mAddAlwaysOption.setOnPreferenceChangeListener((preference, newValue) -> {
            if (mUpdatingMutualExclusion) return true;
            boolean enabled = Boolean.TRUE.equals(newValue);
            mUpdatingMutualExclusion = true;
            try {
                if (enabled) {
                    mMiShareNotAuto.setChecked(false);
                    mMiShareNotAuto.setEnabled(false);
                } else {
                    mMiShareNotAuto.setEnabled(true);
                }
            } finally {
                mUpdatingMutualExclusion = false;
            }
            return true;
        });

        mUpdatingMutualExclusion = true;
        try {
            if (mMiShareNotAuto.isChecked()) {
                // 两者同时开启时保留旧开关，避免改变既有用户的行为。
                mAddAlwaysOption.setChecked(false);
                mAddAlwaysOption.setEnabled(false);
                mMiShareNotAuto.setEnabled(true);
            } else if (mAddAlwaysOption.isChecked()) {
                mMiShareNotAuto.setChecked(false);
                mMiShareNotAuto.setEnabled(false);
                mAddAlwaysOption.setEnabled(true);
            } else {
                mMiShareNotAuto.setEnabled(true);
                mAddAlwaysOption.setEnabled(true);
            }
        } finally {
            mUpdatingMutualExclusion = false;
        }
    }
}
