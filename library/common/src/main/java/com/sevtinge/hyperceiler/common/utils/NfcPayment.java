// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.common.utils;

import com.sevtinge.hyperceiler.common.utils.api.ProjectApi;

/** Shared preference keys and read-only query contract between the settings page and NFC. */
public final class NfcPayment {
    public static final String TAG = "HyperCeiler.NfcPayment";
    public static final String PACKAGE = "com.android.nfc";
    public static final String ESE_WALLET = "com.android.nfc/com.android.nfc.cardemulation.ESEWalletDummyService";

    public static final String ENABLED = "prefs_key_nfc_auto_payment";
    public static final String PRESET = "prefs_key_nfc_payment_preset";

    public static final String QUERY = ProjectApi.mAppModulePkg + ".action.QUERY_NFC_PAYMENT";
    public static final String QUERY_URI = "content://" + ProjectApi.mAppModulePkg + ".provider.sharedprefs/nfc_payment_query";
    public static final String REPLY = "nfc_payment_reply";
    public static final String COMPONENTS = "components";
    public static final String CURRENT = "current";
    public static final String ERROR = "error";

    public static final int OK = 0;
    public static final int NO_RESPONSE = 1;
    public static final int REGISTRY_FAILED = 2;
    public static final int SETTINGS_FAILED = 3;
    public static final int OBSERVER_FAILED = 4;
    public static final int NFC_DISABLED = 6;
    public static final int TASKS_FAILED = 7;
    public static final int NFC_MISSING = 8;

    private NfcPayment() {}
}
