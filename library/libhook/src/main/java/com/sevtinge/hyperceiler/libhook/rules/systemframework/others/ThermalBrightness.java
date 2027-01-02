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
package com.sevtinge.hyperceiler.libhook.rules.systemframework.others;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.findAndHookConstructor;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.setBooleanField;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class ThermalBrightness extends BaseHook {
    public final String displayPowerControllerImpl = "com.android.server.display.DisplayPowerControllerImpl";
    public final String automaticBrightnessControllerImpl = "com.android.server.display.AutomaticBrightnessControllerImpl";
    public final String thermalBrightnessController = "com.android.server.display.ThermalBrightnessController";
    public final String temperatureController = "com.android.server.display.TemperatureController";
    public final String thermalHelper = "com.android.server.audio.MultimediaMiPerception.utils.ThermalHelper";
    public final String thermalObserver = "com.android.server.display.ThermalObserver";


    @Override
    public void init() {
        // 澎湃 OS 4 的空闲调暗有独立入口。未识别时保持原状，避免改动温控。
        if (isMoreHyperOSVersion(4f)) {
            ScreenIdleDimOS4.install();
            return;
        }

        try {
            findClass(displayPowerControllerImpl);
            findAndHookConstructor(displayPowerControllerImpl,
                new IMethodHook() {
                    @Override
                    public void after(HookParam param) {
                        setBooleanField(param, "SUPPORT_TEMEPERATURE_CONTROL", false);
                        setBooleanField(param, "mThermalBrightnessControlAvailable", false);
                        setBooleanField(param, "mApplyThermalBrightnessRate", false);
                    }
                }
            );
        } catch (Throwable e) {
            XposedLog.e(TAG, getPackageName(), "No found class: " + e);
        }

        try {
            findClass(automaticBrightnessControllerImpl);
            findAndHookConstructor(automaticBrightnessControllerImpl,
                new IMethodHook() {
                    @Override
                    public void after(HookParam param) {
                        setBooleanField(param, "SUPPORT_TEMEPERATURE_CONTROL", false);
                    }
                }
            );
        } catch (Throwable e) {
            XposedLog.e(TAG, getPackageName(), "No found class: " + e);
        }

        if (isMoreAndroidVersion(36)) {
            try {
                findClass(thermalHelper).getDeclaredMethod("updateTemperature");
                findAndHookMethod(thermalHelper,
                    "updateTemperature", new IMethodHook() {
                        @Override
                        public void before(HookParam param) {
                            param.setResult(null);
                        }
                    }
                );
            } catch (NoSuchMethodException e) {
                XposedLog.e(TAG, getPackageName(), "Don't Have updateTemperature: " + e);
            } catch (Throwable ne) {
                XposedLog.e(TAG, getPackageName(), "Class not found: " + ne);
            }
        } else {
            try {
                findClass(temperatureController).getDeclaredMethod("updateTemperature");
                findAndHookMethod(temperatureController,
                    "updateTemperature", new IMethodHook() {
                        @Override
                        public void before(HookParam param) {
                            param.setResult(null);
                        }
                    }
                );
            } catch (NoSuchMethodException e) {
                XposedLog.e(TAG, getPackageName(), "Don't Have updateTemperature: " + e);
            } catch (Throwable ne) {
                XposedLog.e(TAG, getPackageName(), "Class not found: " + ne);
            }
        }

        try {
            findClass(thermalObserver).getDeclaredMethod("updateTemperature");
            findAndHookMethod(thermalObserver,
                "updateTemperature", new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        param.setResult(null);
                    }
                }
            );
        } catch (NoSuchMethodException e) {
            XposedLog.e(TAG, getPackageName(), "Don't Have updateTemperature: " + e);
        } catch (Throwable ne) {
            XposedLog.e(TAG, getPackageName(), "Class not found: " + ne);
        }

        hookAllMethods("com.android.server.display.DisplayPowerControllerImpl",
            "adjustBrightnessByThermal", new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    param.setResult(param.getArgs()[0]);
                }
            }
        );

        try {
            findClassIfExists(displayPowerControllerImpl).getDeclaredMethod("updateThermalBrightness", float.class);
            findAndHookMethod(displayPowerControllerImpl,
                "updateThermalBrightness", float.class, new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        param.setResult(null);
                    }
                }
            );
        } catch (NoSuchMethodException e) {
            XposedLog.e(TAG, getPackageName(), "Don't Have updateThermalBrightness: " + e);
        }

        try {
            findClassIfExists(thermalBrightnessController).getDeclaredMethod("updateThermalBrightnessIfNeeded");
            findAndHookMethod(thermalBrightnessController,
                "updateThermalBrightnessIfNeeded", new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        param.setResult(false);
                    }
                }
            );
        } catch (NoSuchMethodException e) {
            XposedLog.e(TAG, getPackageName(), "Don't Have updateThermalBrightnessIfNeeded: " + e);
        }

        try {
            findClassIfExists(thermalBrightnessController).getDeclaredMethod("updateConditionState", int.class);
            findAndHookMethod(thermalBrightnessController, "updateConditionState", int.class, new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    param.setResult(null);
                }
            });
        } catch (NoSuchMethodException e) {
            XposedLog.e(TAG, getPackageName(), "Don't Have updateConditionState: " + e);
        }
    }
}
