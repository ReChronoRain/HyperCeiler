// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.nfc;

import static android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND;

import com.sevtinge.hyperceiler.common.utils.NfcPayment;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collection;

/**
 * Register from the NFC process, which already holds PACKAGE_USAGE_STATS. Both listener
 * overloads are System APIs. No hooks into system_server or the NFC APK's private classes.
 * All registration changes are serialized by the payment worker.
 */
final class PaymentUidObserver {
    interface Callback {
        void changed(int uid, boolean foreground);
    }

    private final Object manager;
    private final Callback callback;
    private Object listener;
    private Method remove;
    private int[] watched;

    PaymentUidObserver(Object manager, Callback callback) {
        this.manager = manager;
        this.callback = callback;
    }

    void watch(Collection<Integer> candidates) throws ReflectiveOperationException {
        watch(candidates, Class.forName("android.app.ActivityManager$OnUidImportanceListener"));
    }

    void watch(Collection<Integer> candidates, Class<?> type) throws ReflectiveOperationException {
        int[] uids = candidates.stream().mapToInt(Integer::intValue).distinct().sorted().toArray();
        if (Arrays.equals(watched, uids)) return;
        stop();
        if (uids.length == 0) return;

        Class<?> api = manager.getClass();
        remove = api.getMethod("removeOnUidImportanceListener", type);
        Object next = Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{type},
            (proxy, method, args) -> switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "toString" -> NfcPayment.TAG;
                case "onUidImportance" -> {
                    callback.changed((int) args[0], (int) args[1] == IMPORTANCE_FOREGROUND);
                    yield null;
                }
                default -> null;
            });

        // Recent Android versions can filter at the source. Older versions filter in PaymentEvents.
        try {
            api.getMethod("addOnUidImportanceListener", type, int.class, int[].class)
                .invoke(manager, next, IMPORTANCE_FOREGROUND, uids);
        } catch (ReflectiveOperationException | UnsupportedOperationException unavailable) {
            api.getMethod("addOnUidImportanceListener", type, int.class)
                .invoke(manager, next, IMPORTANCE_FOREGROUND);
        }
        listener = next;
        watched = uids;
    }

    void stop() throws ReflectiveOperationException {
        if (listener == null) return;
        remove.invoke(manager, listener);
        listener = null;
        watched = null;
    }
}
