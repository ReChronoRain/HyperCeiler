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

import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.common.log.AndroidLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.common.utils.ShellUtils;
import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.libhook.utils.api.PropUtils;

import fan.preference.DropDownPreference;

public class VolumeSettings extends DashboardFragment {

    public static final String STEPS = "prefs_key_system_framework_volume_steps";
    private static final String MEDIA_STEPS = "prefs_key_system_framework_volume_media_steps_enable";

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.framework_volume;
    }

    @Override
    public void initPrefs() {
        if (supportsVolumeSteps()) initVolumeSteps();

        DropDownPreference defaultVolumeStream = findPreference("prefs_key_system_framework_default_volume_stream");

        if (defaultVolumeStream == null) return;
        defaultVolumeStream.setOnPreferenceChangeListener((preference, o) -> {
            try {
                String command = "settings put secure system_framework_default_volume_stream " + Integer.parseInt((String) o);
                ShellUtils.execCommand(command, true);
            } catch (Throwable e) {
                AndroidLog.e("VolumeSettings", "Throwable: " + e.getMessage());
            }
            return true;
        });
    }

    /** 页面和搜索都按系统版本号判断，保留四代小版本。 */
    public static boolean supportsVolumeSteps() {
        String code = PropUtils.getProp("ro.mi.os.version.code");
        return "4".equals(code) || (code != null && code.matches("4[.][0-9]+"));
    }

    private void initVolumeSteps() {
        DropDownPreference steps = findPreference(STEPS);
        SwitchPreference media = findPreference(MEDIA_STEPS);
        if (steps == null || media == null) return;

        // 下拉框仅负责显示。旧滑杆和系统音频服务共用整数百分比，打开页面不写入默认值。
        int current = PrefsBridge.getInt(STEPS, 0);
        boolean legacy = current != 0 && current != 125 && current != 150;
        if (legacy) {
            // 保留旧版自定义值的显示，切换后只允许选取已经核实的档位。
            steps.setEntries(new String[]{getString(R.string.array_default), "1.25×", "1.50×", current + "%"});
            steps.setEntryValues(new String[]{"0", "125", "150", String.valueOf(current)});
        }
        steps.setValue(String.valueOf(current));
        steps.setVisible(true);

        // 两项都能改变媒体音量上限。旧配置若同时开启，允许先关闭媒体阶数。
        steps.setEnabled(!media.isChecked());
        media.setEnabled(current == 0 || media.isChecked());
        media.setOnPreferenceChangeListener((preference, value) ->
            changeMediaSteps(steps, media, Boolean.TRUE.equals(value)));
        steps.setOnPreferenceChangeListener((preference, value) ->
            changeVolumeSteps(steps, media, legacy, value));
    }

    private static boolean changeMediaSteps(DropDownPreference steps, SwitchPreference media, boolean enabled) {
        boolean original = PrefsBridge.getInt(STEPS, 0) == 0;
        if (enabled && !original) return false;
        steps.setEnabled(!enabled);
        media.setEnabled(original || enabled);
        return true;
    }

    private static boolean changeVolumeSteps(DropDownPreference steps, SwitchPreference media, boolean legacy, Object value) {
        if (media.isChecked() || !(value instanceof String choice)) return false;
        int percent = volumePercent(choice);
        if (percent < 0) return false;
        if (PrefsBridge.getInt(STEPS, 0) == percent) return true;
        PrefsBridge.putInt(STEPS, percent);
        if (PrefsBridge.getInt(STEPS, 0) != percent) return false;
        if (legacy) {
            steps.setEntries(R.array.volume_step_labels);
            steps.setEntryValues(R.array.volume_step_percentages);
        }
        media.setEnabled(percent == 0);
        return true;
    }

    private static int volumePercent(String choice) {
        return switch (choice) {
            case "0" -> 0;
            case "125" -> 125;
            case "150" -> 150;
            default -> -1;
        };
    }
}
