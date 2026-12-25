// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.nfc;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.nfc.NfcAdapter;
import android.nfc.cardemulation.CardEmulation;
import android.os.Process;
import android.provider.Settings;

import com.sevtinge.hyperceiler.common.utils.NfcPayment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;

/** Query inside the NFC service. CardEmulation.getServices requires WRITE_SECURE_SETTINGS. */
final class PaymentServices {
    private static final String SETTING = "nfc_payment_default_component";
    private final Context context;
    private boolean knownEseWallet;

    PaymentServices(Context context) {
        this.context = context;
    }

    String current() {
        String value = Settings.Secure.getString(context.getContentResolver(), SETTING);
        ComponentName component = value == null ? null : ComponentName.unflattenFromString(value);
        return component == null ? null : component.flattenToString();
    }

    boolean write(String component) {
        return Settings.Secure.putString(context.getContentResolver(), SETTING, component);
    }

    /** Null means NFC is off. An empty list is a successful response with no registered apps. */
    ArrayList<String> options(String current) throws ReflectiveOperationException {
        NfcAdapter adapter = NfcAdapter.getDefaultAdapter(context);
        if (adapter == null || !adapter.isEnabled()) return null;
        // Same registry as Settings' PaymentBackend. Do not re-filter by AID, HCE or app type.
        List<?> services = PaymentRegistry.read(adapter, () -> CardEmulation.getInstance(adapter));
        SortedSet<String> components = readComponents(services);
        // Some HyperOS builds add the secure-element wallet in Settings itself.
        if (NfcPayment.ESE_WALLET.equals(current) || installed(NfcPayment.ESE_WALLET)) {
            knownEseWallet = true;
            components.add(NfcPayment.ESE_WALLET);
        }
        return new ArrayList<>(components);
    }

    private static SortedSet<String> readComponents(List<?> services) {
        SortedSet<String> components = new TreeSet<>();
        Exception invalid = null;
        for (Object service : services) {
            if (service == null) continue;
            try {
                Object value = service instanceof ComponentName ? service :
                    service.getClass().getMethod("getComponent").invoke(service);
                if (value instanceof ComponentName name) components.add(name.flattenToString());
            } catch (ReflectiveOperationException | RuntimeException unsupported) {
                // One vendor-specific record must not hide the other registered apps.
                invalid = unsupported;
            }
        }
        if (!services.isEmpty() && components.isEmpty()) {
            throw new IllegalStateException("No readable NFC payment components", invalid);
        }
        return components;
    }

    Map<String, Integer> packageUids(List<String> options) {
        PackageManager pm = context.getPackageManager();
        Map<String, Integer> uids = new HashMap<>();
        for (String component : options) {
            String pkg = component.substring(0, component.indexOf('/'));
            if (uids.containsKey(pkg)) continue;
            try {
                int uid = pm.getPackageUid(pkg, 0);
                if (uid != Process.myUid()) uids.put(pkg, uid);
            } catch (PackageManager.NameNotFoundException ignored) {
                // Uninstalled between the NFC query and the package lookup.
            }
        }
        return uids;
    }

    boolean installed(String component) {
        boolean ese = NfcPayment.ESE_WALLET.equals(component);
        if (ese && knownEseWallet) return true;
        try {
            return context.getPackageManager().getServiceInfo(
                ComponentName.unflattenFromString(component),
                PackageManager.ComponentInfoFlags.of(ese ? PackageManager.MATCH_SYSTEM_ONLY : 0)).enabled;
        } catch (PackageManager.NameNotFoundException missing) {
            return false;
        }
    }
}
