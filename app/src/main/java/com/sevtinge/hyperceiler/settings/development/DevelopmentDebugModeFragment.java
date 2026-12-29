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

package com.sevtinge.hyperceiler.settings.development;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad;

import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.Drawable;

import androidx.preference.EditTextPreference;
import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.common.log.AndroidLog;
import com.sevtinge.hyperceiler.dashboard.SettingsPreferenceFragment;
import com.sevtinge.hyperceiler.libhook.utils.pkg.DebugModeUtils;
import com.sevtinge.hyperceiler.utils.AppIconCache;
import com.sevtinge.hyperceiler.utils.DialogHelper;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;

import fan.preference.DropDownPreference;

public class DevelopmentDebugModeFragment extends SettingsPreferenceFragment {

    public static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    SwitchPreference mDebugMode;

    DropDownPreference mHomeVersion;
    DropDownPreference mSecurityVersion;
    DropDownPreference mCameraVersion;
    EditTextPreference mEditHomeVersion;

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.prefs_development_debug_mode;
    }

    @Override
    public void initPrefs() {
        mDebugMode = findPreference("prefs_key_development_debug_mode");
        mHomeVersion = findPreference("prefs_key_debug_mode_home");
        mSecurityVersion = findPreference("prefs_key_debug_mode_security");
        mCameraVersion = findPreference("prefs_key_debug_mode_camera");
        mEditHomeVersion = findPreference("prefs_key_debug_mode_home_edit");

        mDebugMode.setOnPreferenceChangeListener((preference, newValue) -> {
            boolean isDebug = (boolean) newValue;
            if (isDebug) {
                DialogHelper.showDialog(getActivity(), R.string.debug_mode, R.string.open_debug_mode_tips, (dialog, which) -> {
                    /*Toast.makeText(getActivity(), com.sevtinge.hyperceiler.core.R.string.feature_doing_func, Toast.LENGTH_LONG).show();
                    mDebugMode.setChecked(false);*/
                    dialog.dismiss();
                }, (dialog, which) -> {
                    mDebugMode.setChecked(false);
                    dialog.dismiss();
                });
            }
            return true;
        });

        int currentHomeValue = parseIntSafe(getSharedPreferences().getString("prefs_key_debug_mode_home", "0"));

        if (isPad()) {
            mHomeVersion.setEntries(com.sevtinge.hyperceiler.core.R.array.debug_mode_home_pad);
            mHomeVersion.setEntryValues(com.sevtinge.hyperceiler.core.R.array.debug_mode_home_pad_value);
        }

        mEditHomeVersion.setVisible(currentHomeValue == 1);

        mHomeVersion.setOnPreferenceChangeListener((preference, newValue) -> {
            int newVal = parseIntSafe(newValue);
            boolean custom = newVal == 1;
            mEditHomeVersion.setVisible(custom);
            // The editor keeps its value when hidden. Re-selecting it does not fire its listener.
            int selected = custom ? Math.max(0, parseIntSafe(mEditHomeVersion.getText())) : newVal;
            DebugModeUtils.INSTANCE.setChooseResult("com.miui.home", selected);
            return true;
        });

        setSimpleDropDownListener(mSecurityVersion, "com.miui.securitycenter");
        setSimpleDropDownListener(mCameraVersion, "com.android.camera");

        mEditHomeVersion.setOnPreferenceChangeListener((preference, newValue) -> {
            int newVal = parseIntSafe(newValue);
            if (newVal <= 0) return false;
            DebugModeUtils.INSTANCE.setChooseResult("com.miui.home", newVal);
            return true;
        });

        setPreference();
    }

    private void setSimpleDropDownListener(DropDownPreference pref, String packageName) {
        if (pref == null) return;
        pref.setOnPreferenceChangeListener((preference, newValue) -> {
            int newVal = parseIntSafe(newValue);
            DebugModeUtils.INSTANCE.setChooseResult(packageName, newVal);
            return true;
        });
    }

    private int parseIntSafe(Object value) {
        if (value == null) return 0;
        try {
            return Integer.parseInt(value.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void setPreference() {
        if (getContext() == null) {
            return;
        }
        int iconSize = getResources().getDimensionPixelSize(R.dimen.miuix_preference_icon_height);
        Resources resources = getResources();
        try (XmlResourceParser xml = resources.getXml(R.xml.prefs_development_debug_mode)) {
            int event = xml.getEventType();
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && "fan.preference.DropDownPreference".equals(xml.getName())) {
                    String key = xml.getAttributeValue(ANDROID_NS, "key");
                    String summary = xml.getAttributeValue(ANDROID_NS, "summary");
                    if (key != null && summary != null) {
                        String name = getPackageName(summary);
                        DropDownPreference preferenceHeader = findPreference(key);
                        if (preferenceHeader != null) {
                            Drawable cachedIcon = AppIconCache.getCached(requireContext(), summary, iconSize);
                            if (cachedIcon != null) {
                                preferenceHeader.setIcon(cachedIcon);
                            } else {
                                AppIconCache.loadIconAsync(requireContext(), summary, iconSize, icon -> {
                                    if (icon != null && isAdded()) {
                                        preferenceHeader.setIcon(icon);
                                    }
                                });
                            }
                            if (!"android".equals(summary) && name != null) preferenceHeader.setTitle(name);
                        }
                    }
                }
                event = xml.next();
            }
        } catch (XmlPullParserException | IOException e) {
            AndroidLog.e("DevelopmentDebugModeFragment", "An error occurred when reading the XML:", e);
        }
    }

    private String getPackageName(String packageName) {
        try {
            return (String) requireContext().getPackageManager()
                .getApplicationLabel(requireContext().getPackageManager().getApplicationInfo(packageName, 0));
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }
}
