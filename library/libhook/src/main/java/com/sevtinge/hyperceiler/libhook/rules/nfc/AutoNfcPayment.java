// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.nfc;

import android.app.ActivityManager.RunningAppProcessInfo;
import android.app.Application;
import android.os.Process;
import android.os.UserHandle;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** Reuse the NFC process's existing UID observer. Never hook the task manager or launcher. */
public final class AutoNfcPayment extends BaseHook {
    private volatile PaymentController controller;
    private volatile boolean closed;

    @Override public void init() {
        if (!"com.android.nfc".equals(Application.getProcessName())
            || !Process.myUserHandle().equals(UserHandle.getUserHandleForUid(0))) return;

        Class<?> utils = findClassIfExists("com.android.nfc.ForegroundUtils");
        if (utils == null) {
            XposedLog.w(TAG, "NFC foreground observer unavailable");
            return;
        }
        if (findAndHookMethod(utils, "onUidImportance", int.class, int.class, new IMethodHook() {
            @Override public void after(HookParam param) {
                PaymentController active = controller;
                if (active != null && !closed) {
                    active.onImportance((int) param.getArgs()[0],
                        (int) param.getArgs()[1] == RunningAppProcessInfo.IMPORTANCE_FOREGROUND);
                }
            }
        }) == null) return;

        registerHotReloadCleanup(() -> {
            closed = true;
            if (controller != null) controller.close();
        });
        runOnApplicationAttach(context -> context.getMainExecutor().execute(() -> {
            if (closed || controller != null) return;
            try {
                controller = new PaymentController(context, PrefsBridge.getSharedPreferences());
                controller.start();
            } catch (Throwable error) {
                if (controller != null) controller.close();
                XposedLog.w(TAG, "Unable to initialize NFC payment switching", error);
            }
        }));
    }
}
