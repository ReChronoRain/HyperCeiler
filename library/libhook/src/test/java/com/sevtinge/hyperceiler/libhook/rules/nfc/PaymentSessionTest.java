// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.nfc;

import static com.sevtinge.hyperceiler.common.utils.NfcPayment.ESE_WALLET;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class PaymentSessionTest {
    private static final String UNION = "com.unionpay/com.unionpay.uppay.hce.ApduService";
    private static final String OTHER = "org.example/org.example.Transit";
    private static final List<String> OPTIONS = List.of(ESE_WALLET, UNION, OTHER);
    private final PaymentSession session = new PaymentSession();
    private final List<String> writes = new ArrayList<>();
    private String current = ESE_WALLET;

    private void enter(String pkg) {
        session.update(pkg, ESE_WALLET, OPTIONS, current, target -> {
            current = target;
            return writes.add(target);
        });
    }

    @Test public void unionPayAndBackToHome() {
        enter("com.unionpay");
        enter("com.unionpay");
        enter("com.miui.home");
        enter("com.android.settings");
        assertEquals(List.of(UNION, ESE_WALLET), writes);
    }

    @Test public void switchDirectlyToAnyListedServiceThenDisable() {
        enter("com.unionpay");
        enter("org.example");
        enter(null);
        assertEquals(List.of(UNION, OTHER, ESE_WALLET), writes);
    }

    @Test public void unrelatedPackagesAndPrefixesDoNothing() {
        current = OTHER;
        enter("com.union");
        enter("com.unionpay.clone");
        enter(null);
        assertTrue(writes.isEmpty());
    }

    @Test public void restoreEvenIfServiceWasAlreadySelected() {
        current = UNION;
        enter("com.unionpay");
        enter(null);
        assertEquals(List.of(ESE_WALLET), writes);
    }

    @Test public void respectManualOverrideOnExit() {
        enter("com.unionpay");
        current = OTHER;
        enter("launcher");
        assertEquals(List.of(UNION), writes);
        assertFalse(session.active());
    }

    @Test public void missingPresetCannotStartSession() {
        session.update("com.unionpay", "missing/service", OPTIONS, current, writes::add);
        assertTrue(writes.isEmpty());
        assertFalse(session.active());
    }

    @Test public void doNotWriteRemovedPreset() {
        enter("com.unionpay");
        session.update("launcher", ESE_WALLET, List.of(UNION), current, writes::add);
        assertEquals(List.of(UNION), writes);
    }

    @Test public void preferConfiguredComponentWhenPackageHasSeveral() {
        session.update("org.example", OTHER, List.of("org.example/org.example.A", OTHER), current, writes::add);
        assertEquals(List.of(OTHER), writes);
        assertFalse(session.active());
    }

    @Test public void recoveryUsesOnlyTheVerifiedPreset() {
        assertNull(session.verifiedPreset());
        enter("com.unionpay");
        assertEquals(ESE_WALLET, session.verifiedPreset());
        session.update(null, "unknown/Service", List.of(session.verifiedPreset()), current, writes::add);
        assertEquals(List.of(UNION, ESE_WALLET), writes);
        assertNull(session.verifiedPreset());
    }

    @Test public void keepCurrentComponentWhenAppHasSeveralAndPresetIsElsewhere() {
        current = OTHER;
        session.update("org.example", ESE_WALLET, List.of(ESE_WALLET, "org.example/org.example.A", OTHER),
            current, writes::add);
        assertTrue(writes.isEmpty());
        enter(null);
        assertEquals(List.of(ESE_WALLET), writes);
    }

    @Test public void failedWriteDoesNotClaimOwnershipOrForgetRestore() {
        session.update("com.unionpay", ESE_WALLET, OPTIONS, current, target -> false);
        assertFalse(session.active());
        enter("com.unionpay");
        session.update(null, ESE_WALLET, OPTIONS, current, target -> false);
        assertTrue(session.active());
        enter(null);
        assertEquals(List.of(UNION, ESE_WALLET), writes);
    }
}
