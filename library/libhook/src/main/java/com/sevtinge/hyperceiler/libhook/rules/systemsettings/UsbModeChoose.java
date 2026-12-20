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
package com.sevtinge.hyperceiler.libhook.rules.systemsettings;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Bundle;
import android.util.ArrayMap;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import java.util.Locale;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class UsbModeChoose extends BaseHook {
    private static final String USB_BACKEND_CLASS = "com.android.settings.connecteddevice.usb.UsbBackend";
    private static final String USB_PREF_ACTIVITY_CLASS =
        "com.android.settings.connecteddevice.usb.UsbPreferenceActivity";
    private static final String TETHERING_SERVICE = "tethering";
    private static final String SET_CURRENT_FUNCTIONS = "setCurrentFunctions";
    private static final int MODE_CHARGE_ONLY = 1;
    private static final int MODE_MTP = 2;
    private static final int MODE_PTP = 3;
    private static final int MODE_MIDI = 4;
    private static final int MODE_REVERSE_CHARGE = 5;
    private static final int MODE_TETHERING = 6;

    ArrayMap<String, Integer> mode = new ArrayMap<>();

    ArrayMap<Integer, String> getMode = new ArrayMap<>();
    int mChoose = PrefsBridge.getStringAsInt("system_settings_usb_mode_choose", 0);

    boolean modes = PrefsBridge.getBoolean("system_settings_usb_mode");
    boolean addAll = false;
    Resources resources;
    Activity activity;
    Locale locale;
    Configuration configuration;
    String[] allMode = {
        "",
        "仅限充电",
        "传输文件",
        "传输照片",
        "MIDI模式",
        "反向充电",
        "USB 网络共享"
    };

    @Override
    public void init() {
        Class<?> usbModeChooser = findClassIfExists(
            "com.android.settings.connecteddevice.usb.UsbModeChooserActivity");
        if (usbModeChooser == null) {
            initOs4();
            return;
        }
        initLegacy(usbModeChooser);
    }

    private void initOs4() {
        Class<?> usbPrefActivity = findClassIfExists(USB_PREF_ACTIVITY_CLASS);
        if (usbPrefActivity == null) return;
        Class<?> usbBackendClass = findClassIfExists(USB_BACKEND_CLASS);
        findAndHookMethod(usbPrefActivity, "onCreate", Bundle.class, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Activity prefActivity = (Activity) param.getThisObject();
                if (mChoose != 0 && usbBackendClass != null) {
                    applyOs4UsbMode(prefActivity, usbBackendClass);
                }
                if (modes) {
                    callMethod(prefActivity, "dismissDialogAndFinish");
                }
            }
        });
    }

    private void applyOs4UsbMode(Activity prefActivity, Class<?> usbBackendClass) {
        if (mChoose == MODE_TETHERING) {
            Object tethering = prefActivity.getSystemService(TETHERING_SERVICE);
            if (tethering != null) {
                int end = (int) callMethod(tethering, "setUsbTethering", true);
                XposedLog.i(TAG, "tethering: " + end);
            }
            return;
        }
        Object backend = newInstance(usbBackendClass, prefActivity);
        if (mChoose == MODE_REVERSE_CHARGE) {
            if ((boolean) callMethod(backend, "areAllRolesSupported")) {
                callMethod(backend, "setPowerRole", 1);
            } else {
                XposedLog.e(TAG, "Your phone can't reverse charging.");
            }
            return;
        }
        long functions = resolveOs4Functions(mChoose);
        if (functions >= 0L) {
            callMethod(backend, SET_CURRENT_FUNCTIONS, functions);
        }
    }

    private static long resolveOs4Functions(int choose) {
        switch (choose) {
            case MODE_CHARGE_ONLY:
                return 0L;
            case MODE_MTP:
                return 4L;
            case MODE_PTP:
                return 16L;
            case MODE_MIDI:
                return 8L;
            default:
                return -1L;
        }
    }

    private void initLegacy(Class<?> usbModeChooser) {
        if (mChoose != 0
            && findMethodExactIfExists(usbModeChooser, "getTitleMiui12", long.class) == null) return;

        if (mChoose != 0 || modes) {
            findAndHookMethod(usbModeChooser,
                "onCreate", Bundle.class, new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        activity = (Activity) param.getThisObject();
                    }
                }
            );
        }

        if (mChoose != 0) {
            findAndHookMethod(usbModeChooser,
                "initModesList", long[].class, new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        // XposedLog.e(TAG, "long: " + param.args[0]);
                        long[] jArr = {0, 8, 4, 16, 128};
                        if (addAll || activity == null) return;
                        setLanguage(activity);
                        try {
                            for (long l : jArr) {
                                int getTitle = (int) callStaticMethod(
                                    usbModeChooser, "getTitleMiui12", l);
                                if (getTitle != 0) {
                                    String get = (String) callMethod(
                                        param.getThisObject(), "getString", getTitle
                                    );
                                    mode.put(get, (int) l);
                                    // XposedLog.e(TAG, "get: " + get);
                                }
                            }
                            if (mode.size() == jArr.length) {
                                mode.put("USB 网络共享", -1);
                                addAll = true;
                            }
                        } finally {
                            revertLanguage();
                        }
                    }
                }
            );

            findAndHookMethod(usbModeChooser,
                "initDialog", new IMethodHook() {
                    @SuppressLint("WrongConstant")
                    @Override
                    public void before(HookParam param) {
                        if (activity == null) return;
                        String action = activity.getIntent().getAction();
                        // XposedLog.e(TAG, "ac: " + action);
                        if (getMode.isEmpty())
                            setAllMode();
                        if (action == null) {
                            Integer choose = mode.get(getMode.get(mChoose));
                            if (choose == null) return;
                            // XposedLog.e(TAG, "choose: " + choose);
                            if (choose != -1) {
                                Object mBackend = getObjectField(param.getThisObject(), "mBackend");
                                // XposedLog.e(TAG, "cc: " + getMode.get(mChoose));
                                if (getMode.get(mChoose).equals("反向充电")) {
                                    if ((boolean) callMethod(param.getThisObject(), "isSupportReverseCharging")) {
                                        callMethod(mBackend, SET_CURRENT_FUNCTIONS, (long) choose);
                                    } else {
                                        XposedLog.e(TAG, "Your phone can't reverse charging.");
                                    }
                                } else {
                                    callMethod(mBackend, SET_CURRENT_FUNCTIONS, (long) choose);
                                    // XposedLog.e(TAG, "set: " + choose + " name: " + getMode.get(mChoose));
                                }
                            } else if (choose == -1) {
                                Object tethering = activity.getSystemService(TETHERING_SERVICE);
                                int end = (int) callMethod(tethering, "setUsbTethering", true);
                                XposedLog.i(TAG, "tethering: " + end);
                            }
                            if (modes) {
                                param.setResult(null);
                                activity.finish();
                            }
                            // XposedLog.e(TAG, "finish");
                        }
                    }
                }
            );
        } else if (modes) {
            findAndHookMethod(usbModeChooser,
                "initDialog", new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        if (activity == null) return;
                        String action = activity.getIntent().getAction();
                        if (action == null) {
                            param.setResult(null);
                            activity.finish();
                        }
                    }
                }
            );
        }
    }

    public void setAllMode() {
        for (int i = 0; i < allMode.length; i++) {
            String name = allMode[i];
            getMode.put(i, name);
        }
    }

    public void setLanguage(Activity activity) {
        resources = activity.getResources();
        configuration = resources.getConfiguration();
        locale = configuration.locale;
        configuration.setLocale(Locale.SIMPLIFIED_CHINESE);
        resources.updateConfiguration(configuration, null);
    }

    public void revertLanguage() {
        if (configuration != null && resources != null) {
            configuration.setLocale(locale);
            resources.updateConfiguration(configuration, null);
        }
    }
}
