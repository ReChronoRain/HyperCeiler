// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.nfc;

import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.UserHandle;
import android.util.Log;

import com.sevtinge.hyperceiler.common.utils.NfcPayment;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.api.ContextUtils;

/** Bind the settings endpoint independently of any vendor NFC implementation classes. */
public final class AutoNfcPayment extends BaseHook {
    private PaymentController controller;
    private boolean closed;

    @Override public void init() {
        if (!Process.myUserHandle().equals(UserHandle.getUserHandleForUid(0))) return;
        Log.i(NfcPayment.TAG, "NFC rule loaded");
        registerHotReloadCleanup(this::close);

        // Package-ready usually precedes attach. Late injections may have missed it entirely.
        Handler main = new Handler(Looper.getMainLooper());
        main.post(() -> start(ContextUtils.getContextNoError(ContextUtils.FLAG_CURRENT_APP)));
        runOnApplicationAttach(context -> main.post(() -> start(context)));
    }

    private synchronized void start(Context context) {
        if (closed || controller != null || context == null) return;
        if (!NfcPayment.PACKAGE.equals(context.getPackageName())
            || !NfcPayment.PACKAGE.equals(Application.getProcessName())) return;
        try {
            Context app = context.getApplicationContext();
            controller = new PaymentController(app != null ? app : context, PrefsBridge.getSharedPreferences());
            controller.start();
        } catch (Exception | LinkageError error) {
            Log.w(NfcPayment.TAG, "NFC controller initialization failed", error);
            if (controller != null) controller.close();
            controller = null;
        }
    }

    private synchronized void close() {
        closed = true;
        if (controller != null) controller.close();
    }
}
