// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.provider;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Messenger;

import com.sevtinge.hyperceiler.common.utils.NfcPayment;

import java.util.concurrent.atomic.AtomicReference;

/** One-shot fallback for devices that restrict broadcasts to the NFC app. No data is stored. */
public final class NfcPaymentQuery {
    private static final AtomicReference<Messenger> pending = new AtomicReference<>();

    private NfcPaymentQuery() {}

    public static void request(Context context, Messenger reply) {
        pending.set(reply);
        context.getContentResolver().notifyChange(Uri.parse(NfcPayment.QUERY_URI), null, 0);
    }

    public static void cancel(Messenger reply) {
        pending.compareAndSet(reply, null);
    }

    static Bundle take(Context context, String callingPackage) {
        if (context == null || !NfcPayment.PACKAGE.equals(callingPackage)) return null;
        try {
            int uid = context.getPackageManager().getPackageUid(NfcPayment.PACKAGE, PackageManager.MATCH_SYSTEM_ONLY);
            if (Binder.getCallingUid() != uid) return null;
        } catch (PackageManager.NameNotFoundException missing) {
            return null;
        }
        Messenger reply = pending.getAndSet(null);
        if (reply == null) return null;
        Bundle result = new Bundle();
        result.putParcelable(NfcPayment.REPLY, reply);
        return result;
    }
}
