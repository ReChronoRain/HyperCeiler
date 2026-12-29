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
package com.sevtinge.hyperceiler.home.helper;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.SUPPORT_FULL;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.SUPPORT_NOT;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.SUPPORT_PARTIAL;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.getSupportStatus;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.getSystemVersionIncremental;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.getVersionListText;

import android.os.Build;

import androidx.preference.Preference;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.SettingsPreferenceFragment;

public class SupportVersionFragment extends SettingsPreferenceFragment {

    @Override
    public int getPreferenceScreenResId() {
        return com.sevtinge.hyperceiler.R.xml.prefs_help_support_version;
    }

    @Override
    public void initPrefs() {
        setTitle(R.string.help);

        updateCards(getSupportStatus());
        Preference summary = findPreference("prefs_key_textview_help_support_version");
        if (summary != null) {
            summary.setSummary(buildSummary());
        }
    }

    private void updateCards(int status) {
        setCardVisible("prefs_key_textview_full_support_version", status == SUPPORT_FULL);
        setCardVisible("prefs_key_textview_partial_support_version", status == SUPPORT_PARTIAL);
        setCardVisible("prefs_key_textview_not_support_version", status == SUPPORT_NOT);
    }

    private void setCardVisible(String key, boolean visible) {
        Preference card = findPreference(key);
        if (card != null) {
            card.setVisible(visible);
        }
    }

    private String buildSummary() {
        StringBuilder sb = new StringBuilder(getString(R.string.help_current_system_version))
            .append('\n').append(getCurrentVersionText());
        appendVersions(sb, SUPPORT_FULL, R.string.help_full_support_desc);
        appendVersions(sb, SUPPORT_PARTIAL, R.string.help_partial_support_desc);
        appendVersions(sb, SUPPORT_NOT, R.string.help_not_support_desc);
        return sb.toString();
    }

    private void appendVersions(StringBuilder sb, int status, int title) {
        String versions = getVersionListText(status);
        if (!versions.isEmpty()) {
            sb.append("\n\n").append(getString(title)).append('\n').append(versions);
        }
    }

    private String getCurrentVersionText() {
        String android = "Android " + getAndroidVersion();
        String incremental = getSystemVersionIncremental();
        if (incremental == null) return android;
        String version = incremental.trim();
        if (version.startsWith("OS")) version = version.substring(2).trim();
        return version.isEmpty() ? android : android + " - HyperOS " + version;
    }

    private int getAndroidVersion() {
        return switch (Build.VERSION.SDK_INT) {
            case 37 -> 17;
            case 36 -> 16;
            case 35 -> 15;
            default -> Build.VERSION.SDK_INT;
        };
    }

}
