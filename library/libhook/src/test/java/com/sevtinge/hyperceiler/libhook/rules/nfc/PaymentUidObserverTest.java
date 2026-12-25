// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.nfc;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

public class PaymentUidObserverTest {
    public interface Listener {
        void onUidImportance(int uid, int importance);
    }

    public static class LegacyManager {
        Listener active;
        int registrations;
        int removals;
        public void addOnUidImportanceListener(Listener listener, int cutpoint) {
            assertNull(active);
            assertEquals(100, cutpoint);
            registrations++;
            active = listener;
        }
        public void removeOnUidImportanceListener(Listener listener) {
            assertSame(active, listener);
            active = null;
            removals++;
        }
    }

    public static class ModernManager extends LegacyManager {
        int[] watched;
        boolean reject;
        public void addOnUidImportanceListener(Listener listener, int cutpoint, int[] uids) {
            if (reject) throw new UnsupportedOperationException();
            watched = uids;
            super.addOnUidImportanceListener(listener, cutpoint);
        }
    }

    @Test public void filterByDistinctUidsAndOnlyRegisterOnChanges() throws Exception {
        ModernManager manager = new ModernManager();
        PaymentUidObserver observer = new PaymentUidObserver(manager, (uid, visible) -> {});
        observer.watch(List.of(103, 101, 101), Listener.class);
        observer.watch(List.of(101, 103), Listener.class);
        assertArrayEquals(new int[]{101, 103}, manager.watched);
        assertEquals(1, manager.registrations);
        observer.watch(List.of(101), Listener.class);
        assertArrayEquals(new int[]{101}, manager.watched);
        assertEquals(2, manager.registrations);
        assertEquals(1, manager.removals);
        observer.watch(List.of(), Listener.class);
        observer.stop();
        assertEquals(2, manager.removals);
        assertNull(manager.active);
    }

    @Test public void legacyCallbackWorksWithoutNfcPrivateClasses() throws Exception {
        LegacyManager manager = new LegacyManager();
        List<String> received = new ArrayList<>();
        PaymentUidObserver observer = new PaymentUidObserver(manager,
            (uid, visible) -> received.add(uid + "/" + visible));
        observer.watch(List.of(101), Listener.class);
        assertTrue(manager.active.equals(manager.active));
        assertFalse(manager.active.equals(null));
        assertEquals(System.identityHashCode(manager.active), manager.active.hashCode());
        manager.active.onUidImportance(101, 100);
        manager.active.onUidImportance(101, 400);
        manager.active.onUidImportance(101, 1000);
        assertEquals(List.of("101/true", "101/false", "101/false"), received);
        observer.stop();
        assertNull(manager.active);
    }

    @Test public void brokenFilteredRegistrationUsesLegacyOverload() throws Exception {
        ModernManager manager = new ModernManager();
        manager.reject = true;
        PaymentUidObserver observer = new PaymentUidObserver(manager, (uid, visible) -> {});
        observer.watch(List.of(1001), Listener.class);
        assertEquals(1, manager.registrations);
        assertNotNull(manager.active);
        observer.stop();
        assertEquals(1, manager.removals);
    }

    @Test public void missingListenerApiLeavesNothingRegistered() throws Exception {
        PaymentUidObserver observer = new PaymentUidObserver(new Object(), (uid, visible) -> {});
        assertThrows(NoSuchMethodException.class, () -> observer.watch(List.of(5), Listener.class));
        observer.stop();
    }
}
