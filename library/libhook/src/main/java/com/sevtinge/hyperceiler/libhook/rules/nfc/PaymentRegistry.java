// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.nfc;

import static android.nfc.cardemulation.CardEmulation.CATEGORY_PAYMENT;

import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Supplier;

/** All paths query the same owner-user registry as Android Settings. An empty list is valid. */
final class PaymentRegistry {
    private PaymentRegistry() {}

    static List<?> read(Object adapter, Supplier<?> getManager) throws ReflectiveOperationException {
        try {
            return readManager(getManager.get());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failed) {
            // The NFC app hosts this binder locally. Use its public interface, not the
            // implementation class, which may be a non-public or obfuscated inner class.
            try {
                Method getter = adapter.getClass().getMethod("getCardEmulationService");
                Object binder = getter.invoke(adapter);
                return requireList(getter.getReturnType().getMethod("getServices", int.class, String.class)
                    .invoke(binder, 0, CATEGORY_PAYMENT));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                failed.addSuppressed(unavailable);
                throw failed;
            }
        }
    }

    private static List<?> readManager(Object manager) throws ReflectiveOperationException {
        Class<?> api = manager.getClass();
        try {
            return requireList(api.getMethod("getServices", String.class, int.class)
                .invoke(manager, CATEGORY_PAYMENT, 0));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError incompatible) {
            // Some vendors expose the newer overload but return null or throw at runtime.
            try {
                return requireList(api.getMethod("getServices", String.class).invoke(manager, CATEGORY_PAYMENT));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError legacy) {
                incompatible.addSuppressed(legacy);
                throw incompatible;
            }
        }
    }

    private static List<?> requireList(Object value) {
        if (value instanceof List<?> items) return items;
        throw new IllegalStateException("NFC payment registry unavailable");
    }
}
