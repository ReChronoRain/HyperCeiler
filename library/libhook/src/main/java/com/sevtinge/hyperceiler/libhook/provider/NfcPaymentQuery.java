// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.provider;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;

import com.sevtinge.hyperceiler.common.log.ModuleLog;
import com.sevtinge.hyperceiler.common.utils.NfcPayment;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** One list request. Either transport can reply, but only the first authenticated reply wins. */
public final class NfcPaymentQuery {
    private static final long FALLBACK_MS = 800;
    private static final long TIMEOUT_MS = 3500;
    private static final AtomicReference<Messenger> FALLBACK = new AtomicReference<>();

    public interface Callback {
        void onResult(int status, List<String> components, String current);
    }

    private final Handler handler = new Handler(Looper.getMainLooper(), this::onReply);
    private final Messenger reply = new Messenger(handler);
    private final int nfcUid;
    private Callback callback;

    private NfcPaymentQuery(int uid, Callback callback) {
        nfcUid = uid;
        this.callback = callback;
    }

    public static NfcPaymentQuery request(Context context, Callback callback) {
        try {
            NfcPaymentQuery query = new NfcPaymentQuery(systemNfcUid(context), callback);
            query.send(context);
            return query;
        } catch (PackageManager.NameNotFoundException | SecurityException missing) {
            callback.onResult(NfcPayment.NFC_MISSING, List.of(), null);
            return null;
        }
    }

    private static int systemNfcUid(Context context) throws PackageManager.NameNotFoundException {
        return context.getPackageManager().getPackageUid(NfcPayment.PACKAGE, PackageManager.MATCH_SYSTEM_ONLY);
    }

    private void send(Context context) {
        try {
            context.sendBroadcast(new Intent(NfcPayment.QUERY).setPackage(NfcPayment.PACKAGE)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra(NfcPayment.REPLY, reply));
        } catch (RuntimeException error) {
            ModuleLog.w(NfcPayment.TAG, "NFC list broadcast failed", error);
        }
        handler.postDelayed(() -> {
            FALLBACK.set(reply);
            try {
                context.getContentResolver().notifyChange(Uri.parse(NfcPayment.QUERY_URI), null, 0);
            } catch (RuntimeException error) {
                ModuleLog.w(NfcPayment.TAG, "NFC list fallback failed", error);
            }
        }, FALLBACK_MS);
        handler.postDelayed(() -> finish(NfcPayment.NO_RESPONSE, List.of(), null), TIMEOUT_MS);
    }

    private boolean onReply(Message message) {
        if (callback == null || message.sendingUid != nfcUid) return true;
        Bundle data = message.getData();
        List<String> components = data.getStringArrayList(NfcPayment.COMPONENTS);
        finish(data.getInt(NfcPayment.ERROR, NfcPayment.REGISTRY_FAILED),
            components == null ? List.of() : components, data.getString(NfcPayment.CURRENT));
        return true;
    }

    private void finish(int status, List<String> components, String current) {
        Callback result = callback;
        cancel();
        if (result != null) result.onResult(status, components, current);
    }

    public void cancel() {
        callback = null;
        handler.removeCallbacksAndMessages(null);
        FALLBACK.compareAndSet(reply, null);
    }

    /** SharedPrefsProvider may hand the one-shot reply channel only to the system NFC app. */
    static Bundle take(Context context, String callingPackage) {
        if (context == null || !NfcPayment.PACKAGE.equals(callingPackage)) return null;
        try {
            if (Binder.getCallingUid() != systemNfcUid(context)) return null;
        } catch (PackageManager.NameNotFoundException | SecurityException missing) {
            return null;
        }
        Messenger reply = FALLBACK.getAndSet(null);
        if (reply == null) return null;
        Bundle result = new Bundle();
        result.putParcelable(NfcPayment.REPLY, reply);
        return result;
    }
}
