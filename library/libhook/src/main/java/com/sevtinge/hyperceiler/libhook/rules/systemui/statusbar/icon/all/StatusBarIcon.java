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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class StatusBarIcon extends BaseHook {

    @Override
    public void init() {
        Class<?> manager = findClassIfExists("com.android.systemui.statusbar.phone.MiuiIconManagerUtils");
        if (manager == null) return;
        boolean os4 = DeviceHelper.System.isMoreHyperOSVersion(4f);
        List<String> status = blockList(manager, "RIGHT_BLOCK_LIST", os4);
        List<String> control = blockList(manager, "CONTROL_CENTER_BLOCK_LIST", os4);
        if (status == null || control == null || status == control) return;
        hyperIconShowManager(status, control, os4);
    }

    @SuppressWarnings("unchecked")
    private static List<String> blockList(Class<?> manager, String name, boolean os4) {
        Object value;
        try {
            value = getStaticObjectField(manager, name);
        } catch (NoSuchFieldError | RuntimeException unavailable) {
            return null;
        }
        if (!(value instanceof List<?> slots)) return null;
        // Validate both mutable OS4 lists before changing either one. Some views
        // expose read-only wrappers over the manager's actual lists.
        if (os4 && !(slots instanceof ArrayList<?> || slots instanceof LinkedList<?>
            || slots instanceof CopyOnWriteArrayList<?>)) return null;
        for (Object slot : slots) if (!(slot instanceof String)) return null;
        return (List<String>) slots;
    }

    private void hyperIconShowManager(List<String> statusBarList, List<String> ctrlCenterList, boolean os4) {
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_vpn", 0), "vpn", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_alarm_clock", 0), "alarm_clock", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_nfc", 0), "nfc", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_zen", 0), "zen", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_volume", 0), "volume", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_wifi", 0), "wifi", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_wifi", 0), "demo_wifi", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_airplane", 0), "airplane", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_location", 0), "location", statusBarList, ctrlCenterList);
        int microphoneMode = PrefsBridge.getStringAsInt("system_ui_status_bar_icon_mic", 0);
        if (microphoneMode != 0) {
            // MiuiPhoneStatusBarPolicy uses "micphone" for an external microphone plug.
            // This slot is independent of the speakerphone and sensor privacy indicators.
            if (!os4) {
                setIcon(microphoneMode, "speakerphone", statusBarList, ctrlCenterList);
            } else if (statusBarList.contains("micphone") || ctrlCenterList.contains("micphone")) {
                setIcon(microphoneMode, "micphone", statusBarList, ctrlCenterList);
            }
        }
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_hotspot", 0), "hotspot", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_headset", 0), "headset", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_bluetooth", 0), "bluetooth", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_bluetooth_battery", 0), "bluetooth_handsfree_battery", statusBarList, ctrlCenterList);
        // setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_wifi_network_indicator", 0), "network_speed", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_mobile_network_signal_no_card", 0), "no_sim", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_new_hd", 0), "hd", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_car", 0), "car", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_pad", 0), "pad", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_pc", 0), "pc", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_phone", 0), "phone", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_soundbox", 0), "sound_box", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_soundbox_screen", 0), "sound_box_screen", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_soundbox_group", 0), "sound_box_group", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_soundbox_group_stereo", 0), "stereo", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_tv", 0), "tv", statusBarList, ctrlCenterList);
        setIcon(PrefsBridge.getStringAsInt("system_ui_status_bar_icon_wireless_headset", 0), "wireless_headset", statusBarList, ctrlCenterList);

        // setIcon 已直接修改 ArrayList 引用内容（remove/add），
        // OS4 上 RIGHT_BLOCK_LIST/CONTROL_CENTER_BLOCK_LIST 为 public static final，
        // 反射写回会抛 IllegalAccessException，且写回同一引用本就多余。
    }

    private void setIcon(int value, String name, List<String> statusBarList, List<String> controlList){
        // from XiaomiHelper with GPL3
        switch (value) {
            case 1 -> {
                statusBarList.remove(name);
                controlList.remove(name);
            }
            case 12 -> {
                statusBarList.remove(name);
                if (!controlList.contains(name)) controlList.add(name);
            }
            case 11 -> {
                if (!statusBarList.contains(name)) statusBarList.add(name);
                controlList.remove(name);
            }
            case 2 -> {
                if (!statusBarList.contains(name)) statusBarList.add(name);
                if (!controlList.contains(name)) controlList.add(name);
            }
            default -> {
            }
        }
    }

}
