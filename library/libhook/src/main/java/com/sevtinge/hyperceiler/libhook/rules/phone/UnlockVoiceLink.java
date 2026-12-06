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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.phone;

import android.content.Context;
import android.os.PersistableBundle;
import android.provider.Settings;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class UnlockVoiceLink extends BaseHook {

    private static final String KEY_CROSS_SIM_AVAILABLE = "carrier_cross_sim_ims_available_bool";
    private static final String KEY_CROSS_SIM_OPPORTUNISTIC = "enable_cross_sim_calling_on_opportunistic_data_bool";

    @Override
    public void init() {
        findAndHookMethod("com.android.phone.MiuiPhoneUtils", "isSupportVoiceLinkFeature", new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.setResult(true);
            }
        });

        Class<?> cloudControllerClass = findClassIfExists("com.android.phone.CloudController.TelephonyCloudController");
        if (cloudControllerClass != null) {
            BaseHook.setStaticBooleanField(cloudControllerClass, "CLOUD_VOICE_LINK_FEATURE_DISABLED", false);
        }

        hookCarrierConfigLoader();
        hookPhoneAdapter();
        hookQcVoiceLinkController();
    }

    private void hookCarrierConfigLoader() {
        try {
            findAndHookMethod(
                "com.android.phone.CarrierConfigLoader",
                "getConfigForSubIdWithFeature",
                int.class,
                String.class,
                String.class,
                new IMethodHook() {
                    @Override
                    public void after(HookParam param) {
                        Object result = param.getResult();
                        if (result instanceof PersistableBundle) {
                            PersistableBundle bundle = (PersistableBundle) result;
                            if (!bundle.isEmpty()) {
                                bundle.putBoolean(KEY_CROSS_SIM_AVAILABLE, true);
                                bundle.putBoolean(KEY_CROSS_SIM_OPPORTUNISTIC, true);
                            }
                        }
                    }
                }
            );
        } catch (Throwable ignored) {
        }
    }

    private void hookPhoneAdapter() {
        try {
            findAndHookMethod(
                "com.android.phone.PhoneAdapter",
                "setCrossSimCallingEnabled",
                Context.class,
                int.class,
                boolean.class,
                new IMethodHook() {
                    @Override
                    public void after(HookParam param) {
                        Object[] args = param.getArgs();
                        if (args == null || args.length < 3 || !Boolean.TRUE.equals(args[2])) {
                            return;
                        }
                        if (!(args[0] instanceof Context) || !(args[1] instanceof Integer)) {
                            return;
                        }
                        Context context = (Context) args[0];
                        int phoneId = (Integer) args[1];
                        try {
                            Class<?> imsManagerClass = findClassIfExists("com.android.ims.ImsManager");
                            if (imsManagerClass != null) {
                                Object imsManager = callStaticMethod(imsManagerClass, "getInstance", context, phoneId);
                                if (imsManager != null) {
                                    callMethod(imsManager, "setCrossSimCallingEnabled", true);
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
            );
        } catch (Throwable ignored) {
        }
    }

    private void hookQcVoiceLinkController() {
        try {
            findAndHookMethod(
                "com.android.phone.QcVoiceLinkController",
                "setVodataFeature",
                int.class,
                boolean.class,
                boolean.class,
                new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        Object[] args = param.getArgs();
                        if (args == null || args.length < 2 || !Boolean.FALSE.equals(args[1])) {
                            return;
                        }
                        if (!(args[0] instanceof Integer)) {
                            return;
                        }
                        int phoneId = (Integer) args[0];
                        int subId = resolveSubId(phoneId);
                        if (subId < 0) {
                            return;
                        }
                        Context context = getAppContext();
                        if (context == null) {
                            return;
                        }
                        int userSwitch = Settings.Global.getInt(
                            context.getContentResolver(),
                            "cross_sim_call_" + subId,
                            0
                        );
                        if (userSwitch == 1) {
                            param.setResult(null);
                        }
                    }
                }
            );
        } catch (Throwable ignored) {
        }
    }

    private static int resolveSubId(int phoneId) {
        try {
            Class<?> smClass = findClassIfExists("android.telephony.SubscriptionManager");
            if (smClass == null) {
                return -1;
            }
            try {
                Object val = callStaticMethod(smClass, "getSubscriptionId", phoneId);
                if (val instanceof Integer) {
                    int id = (Integer) val;
                    if (id >= 0) {
                        return id;
                    }
                }
            } catch (Throwable ignored) {
            }
            try {
                Object arr = callStaticMethod(smClass, "getSubId", phoneId);
                if (arr instanceof int[]) {
                    int[] ids = (int[]) arr;
                    if (ids.length > 0 && ids[0] >= 0) {
                        return ids[0];
                    }
                }
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static Context getAppContext() {
        try {
            Class<?> atClass = findClassIfExists("android.app.ActivityThread");
            if (atClass != null) {
                Object app = callStaticMethod(atClass, "currentApplication");
                if (app instanceof Context) {
                    return (Context) app;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
