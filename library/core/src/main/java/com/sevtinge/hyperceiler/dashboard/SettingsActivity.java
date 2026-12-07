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
package com.sevtinge.hyperceiler.dashboard;

import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import com.sevtinge.hyperceiler.common.utils.Os4Appearance;
import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.base.SettingsBaseActivity;
import com.sevtinge.hyperceiler.hooker.framework.OtherSettings;
import com.sevtinge.hyperceiler.hooker.home.HomeDockSettings;
import com.sevtinge.hyperceiler.hooker.home.HomeFolderSettings;
import com.sevtinge.hyperceiler.hooker.home.HomeGestureSettings;
import com.sevtinge.hyperceiler.hooker.various.AlertDialogSettings;
import com.sevtinge.hyperceiler.sub.MultiActionSettings;
import com.sevtinge.hyperceiler.utils.PersistConfig;

import fan.preference.PreferenceFragment;

public abstract class SettingsActivity extends SettingsBaseActivity
    implements PreferenceFragment.OnPreferenceStartFragmentCallback {

    @Override
    public void onCreate(Bundle savedInstanceState) {
        if (PersistConfig.isAprilFoolsThemeView) {
            boolean os4Appearance = Os4Appearance.isActive(this);
            setTheme(R.style.AprilFoolsTheme);
            if (os4Appearance) Os4Appearance.apply(this, false);
        }
        super.onCreate(savedInstanceState);
        initCreate();
    }

    public void initCreate() {}

    @Override
    public boolean onPreferenceStartFragment(@NonNull PreferenceFragmentCompat caller, @NonNull Preference pref) {
        boolean isAddPreferenceKey = caller instanceof OtherSettings ||
            caller instanceof HomeDockSettings ||
            caller instanceof HomeFolderSettings ||
            caller instanceof AlertDialogSettings ||
            caller instanceof HomeGestureSettings ||
            caller instanceof MultiActionSettings;

        onStartSettingsForArguments(pref, isAddPreferenceKey);
        return true;
    }

    public void onStartSettingsForArguments(Preference preference, boolean isAddPreferenceKey) {
        onStartSubSettingsForArguments(this, preference, isAddPreferenceKey);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
    }
}
