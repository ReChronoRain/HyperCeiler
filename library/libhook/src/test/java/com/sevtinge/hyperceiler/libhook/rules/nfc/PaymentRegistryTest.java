// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.nfc;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class PaymentRegistryTest {
    private static final List<String> SERVICES = List.of("wallet", "transit");

    public static class Legacy {
        int calls;
        public List<String> getServices(String category) {
            assertEquals("payment", category);
            calls++;
            return SERVICES;
        }
    }

    public static class Modern extends Legacy {
        List<String> result = SERVICES;
        boolean unsupported;

        public List<String> getServices(String category, int user) {
            assertEquals("payment", category);
            assertEquals(0, user);
            if (unsupported) throw new UnsupportedOperationException();
            return result;
        }
    }

    public interface CardService {
        List<String> getServices(int user, String category);
    }

    public static class Adapter {
        int calls;
        public CardService getCardEmulationService() {
            calls++;
            return (user, category) -> {
                assertEquals(0, user);
                assertEquals("payment", category);
                return SERVICES;
            };
        }
    }

    @Test public void useOwnerRegistryAndKeepEveryEntry() throws Exception {
        Modern modern = new Modern();
        assertSame(SERVICES, PaymentRegistry.read(null, () -> modern));
        assertEquals(0, modern.calls);
    }

    @Test public void emptyResultDoesNotUseOtherInterfaces() throws Exception {
        Modern modern = new Modern();
        modern.result = List.of();
        Adapter adapter = new Adapter();
        assertTrue(PaymentRegistry.read(adapter, () -> modern).isEmpty());
        assertEquals(0, modern.calls + adapter.calls);
    }

    @Test public void useLegacyIfNewOverloadIsMissingNullOrBroken() throws Exception {
        assertSame(SERVICES, PaymentRegistry.read(null, Legacy::new));
        Modern modern = new Modern();
        modern.result = null;
        assertSame(SERVICES, PaymentRegistry.read(null, () -> modern));
        modern.unsupported = true;
        assertSame(SERVICES, PaymentRegistry.read(null, () -> modern));
        assertEquals(2, modern.calls);
    }

    @Test public void usePublicInterfaceOfNonPublicService() throws Exception {
        Adapter adapter = new Adapter();
        assertSame(SERVICES, PaymentRegistry.read(adapter, Object::new));
        assertSame(SERVICES, PaymentRegistry.read(adapter, () -> { throw new UnsupportedOperationException(); }));
        assertEquals(2, adapter.calls);
    }

    @Test public void registryFailureIsDistinctFromEmptyList() {
        assertThrows(NoSuchMethodException.class, () -> PaymentRegistry.read(new Object(), Object::new));
    }
}
