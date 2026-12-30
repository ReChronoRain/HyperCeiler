// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.nfc;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Map;

public class PaymentEventsTest {
    private static final Map<String, Integer> LISTED = Map.of("com.unionpay", 10123, "org.transit", 10456);
    private final PaymentEvents events = new PaymentEvents();

    @Test public void unrelatedAndRepeatedCallbacksDoNotWakeTheWorker() {
        events.reset(LISTED, null);
        int wakeups = 0;
        for (int i = 0; i < 100000; i++) {
            if (events.change(1000, i % 2 == 0)) wakeups++;
            if (events.change(10042, i % 2 == 0)) wakeups++;
            if (events.change(10123, true)) wakeups++;
        }
        assertEquals(1, wakeups);
        assertEquals("com.unionpay", events.match("com.unionpay"));
        assertTrue(events.change(10123, false));
        assertFalse(events.change(10123, false));
        assertFalse(events.hasForeground());
    }

    @Test public void noOtherUserOrSharedUidPackageCanSelectAService() {
        events.reset(LISTED, null);
        assertFalse(events.change(1010123, true));
        assertNull(events.match("com.unionpay"));
        assertTrue(events.change(10123, true));
        assertNull(events.match("other.package"));
        assertNull(events.match(null));
    }

    @Test public void lateExitOfAStillAllowsB() {
        events.reset(LISTED, "com.unionpay");
        assertTrue(events.change(10456, true));
        assertTrue(events.change(10123, false));
        assertNull(events.match("com.unionpay"));
        assertEquals("org.transit", events.match("org.transit"));
    }

    @Test public void refreshReplacesFilterEvenWhenTwoPackagesShareOneUid() {
        events.reset(Map.of("wallet", 10123, "transit", 10123), "wallet");
        assertEquals("transit", events.match("transit"));
        assertNull(events.match("unlisted"));
        events.reset(Map.of("transit", 10456), null);
        assertFalse(events.change(10123, true));
        assertTrue(events.change(10456, true));
        assertNull(events.match("wallet"));
        assertEquals("transit", events.match("transit"));
    }

    @Test public void disableOrRemovalClearsForegroundAndIgnoresNewEvents() {
        events.reset(LISTED, "com.unionpay");
        events.reset(Map.of(), null);
        assertFalse(events.hasForeground());
        assertNull(events.match("com.unionpay"));
        assertFalse(events.change(10123, true));
    }
}
