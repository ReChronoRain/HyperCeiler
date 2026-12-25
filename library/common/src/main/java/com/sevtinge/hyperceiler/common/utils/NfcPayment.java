// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.common.utils;

/** Shared preference keys and the read-only NFC service query used by the NFC page. */
public final class NfcPayment {
    private NfcPayment() {}

    public static final String ENABLED = "prefs_key_nfc_auto_payment";
    public static final String PRESET = "prefs_key_nfc_payment_preset";
    public static final String QUERY = "com.sevtinge.hyperceiler.action.QUERY_NFC_PAYMENT";
    public static final String COMPONENTS = "components";
    public static final String CURRENT = "current";
    public static final String ESE_WALLET = "com.android.nfc/com.android.nfc.cardemulation.ESEWalletDummyService";
}
