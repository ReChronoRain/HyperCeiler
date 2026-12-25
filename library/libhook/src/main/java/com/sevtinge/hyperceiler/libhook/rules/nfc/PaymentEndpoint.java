// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.nfc;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.util.Log;

import com.sevtinge.hyperceiler.common.utils.NfcPayment;

import java.util.function.Supplier;

/** A read-only list request never contains a payment component or a settings command. */
final class PaymentEndpoint {
    private static final Uri URI = Uri.parse(NfcPayment.QUERY_URI);
    private final Context context;
    private final Handler worker;
    private final Supplier<Bundle> snapshot;
    private final ContentObserver observer;
    private boolean receiverRegistered;
    private boolean observerRegistered;
    private volatile boolean closed;

    PaymentEndpoint(Context context, Handler worker, Supplier<Bundle> snapshot) {
        this.context = context;
        this.worker = worker;
        this.snapshot = snapshot;
        observer = new ContentObserver(worker) {
            @Override public void onChange(boolean selfChange, Uri uri) {
                if (closed || !URI.equals(uri)) return;
                try {
                    var provider = context.getPackageManager().resolveContentProvider(URI.getAuthority(), 0);
                    if (provider == null || !"com.sevtinge.hyperceiler".equals(provider.packageName)) return;
                    Bundle data = context.getContentResolver().call(URI, NfcPayment.QUERY, null, null);
                    if (data != null) reply(data.getParcelable(NfcPayment.REPLY, Messenger.class), "provider");
                } catch (RuntimeException | LinkageError error) {
                    Log.w(NfcPayment.TAG, "Provider request failed", error);
                }
            }
        };
    }

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (closed || !NfcPayment.QUERY.equals(intent.getAction())) return;
            reply(intent.getParcelableExtra(NfcPayment.REPLY, Messenger.class), "broadcast");
        }
    };

    void start() {
        try {
            context.registerReceiver(receiver, new IntentFilter(NfcPayment.QUERY),
                "hyperceiler.permission.WRITE_SETTINGS", worker, Context.RECEIVER_EXPORTED);
            receiverRegistered = true;
        } catch (RuntimeException | LinkageError error) {
            Log.w(NfcPayment.TAG, "Cannot register payment list receiver", error);
        }
        try {
            context.getContentResolver().registerContentObserver(URI, false, observer);
            observerRegistered = true;
        } catch (RuntimeException | LinkageError error) {
            Log.w(NfcPayment.TAG, "Cannot register payment list fallback", error);
        }
        Log.i(NfcPayment.TAG, "List endpoint ready, broadcast=" + receiverRegistered
            + " provider=" + observerRegistered);
    }

    private void reply(Messenger target, String channel) {
        if (closed || target == null) return;
        Log.i(NfcPayment.TAG, "Received list request via " + channel);
        try {
            Message message = Message.obtain();
            message.setData(snapshot.get());
            target.send(message);
        } catch (RemoteException | RuntimeException | LinkageError error) {
            Log.w(NfcPayment.TAG, "Cannot return payment list", error);
        }
    }

    void close() {
        closed = true;
        try {
            if (receiverRegistered) context.unregisterReceiver(receiver);
        } catch (RuntimeException error) {
            Log.w(NfcPayment.TAG, "Cannot unregister payment list receiver", error);
        }
        try {
            if (observerRegistered) context.getContentResolver().unregisterContentObserver(observer);
        } catch (RuntimeException error) {
            Log.w(NfcPayment.TAG, "Cannot unregister payment list fallback", error);
        }
    }
}
