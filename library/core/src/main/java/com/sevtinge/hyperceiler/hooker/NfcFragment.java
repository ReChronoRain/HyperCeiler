/*
  * This file is part of HyperCeiler.

  * HyperCeiler is free software: you can redistribute it and/or modify
  * it under the terms of the GNU Affero General Public License as
  * published by the Free Software Foundation, either version 3 of the
  * License.

  * This program is distributed in the hope that it will be useful,
  * but WITHOUT ANY WARRANTY; without even the implied warranty of
  * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
  * GNU Affero General Public License for more details.

  * You should have received a copy of the GNU Affero General Public License
  * along with this program.  If not, see <https://www.gnu.org/licenses/>.

  * Copyright (C) 2023-2026 HyperCeiler Contributions
*/
package com.sevtinge.hyperceiler.hooker;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Messenger;
import android.util.Log;

import androidx.preference.Preference;
import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.common.utils.NfcPayment;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.libhook.provider.NfcPaymentQuery;
import com.sevtinge.hyperceiler.prefs.RecommendPreference;

import java.util.List;

import fan.appcompat.app.AlertDialog;

public class NfcFragment extends DashboardFragment {

    private SwitchPreference autoPayment;
    private Preference preset;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Messenger pending;
    private int queryVersion;

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.nfc;
    }

    @Override
    public void initPrefs() {
        autoPayment = findPreference(NfcPayment.ENABLED);
        preset = findPreference(NfcPayment.PRESET);

        Bundle args1 = new Bundle();
        RecommendPreference mRecommend = new RecommendPreference(getContext());
        getPreferenceScreen().addPreference(mRecommend);

        args1.putString(":settings:fragment_args_key", "prefs_key_tsmclient_auto_nfc");
        args1.putInt(":settings:fragment_resId", R.xml.tsmclient);
        mRecommend.addRecommendView(getString(com.sevtinge.hyperceiler.libhook.R.string.tsmclient_auto_nfc),
                null,
                DashboardFragment.class,
                args1,
                com.sevtinge.hyperceiler.libhook.R.string.tsmclient
        );
    }

    @Override
    public void onResume() {
        super.onResume();
        query();
    }

    @Override
    public void onPause() {
        cancelQuery();
        super.onPause();
    }

    private void cancelQuery() {
        ++queryVersion;
        handler.removeCallbacksAndMessages(null);
        if (pending != null) NfcPaymentQuery.cancel(pending);
        pending = null;
    }

    private void query() {
        if (autoPayment == null || preset == null) return;
        cancelQuery();
        int version = queryVersion;
        autoPayment.setOnPreferenceChangeListener((pref, value) -> change(value, false));
        autoPayment.setEnabled(autoPayment.isChecked());
        autoPayment.setSummary(R.string.nfc_auto_payment_desc);
        preset.setSummary(R.string.nfc_payment_loading);
        preset.setEnabled(false);
        Context context = requireContext();
        int nfcUid;
        try {
            nfcUid = context.getPackageManager().getPackageUid(NfcPayment.PACKAGE, PackageManager.MATCH_SYSTEM_ONLY);
        } catch (PackageManager.NameNotFoundException | SecurityException missing) {
            Log.w(NfcPayment.TAG, "NFC system package unavailable", missing);
            showFailure(R.string.nfc_payment_missing);
            return;
        }
        // Messenger preserves the sender UID and does not depend on ordered broadcast results.
        pending = new Messenger(new Handler(Looper.getMainLooper(), message -> {
            if (version != queryVersion || !isResumed() || message.sendingUid != nfcUid) return true;
            cancelQuery();
            Bundle data = message.getData();
            int status = data.getInt(NfcPayment.ERROR, NfcPayment.REGISTRY_FAILED);
            List<String> components = data.getStringArrayList(NfcPayment.COMPONENTS);
            Log.i(NfcPayment.TAG, "Settings received NFC list, status=" + status);
            if (components == null || components.isEmpty()) {
                showFailure(status == NfcPayment.OK ? R.string.nfc_payment_empty : errorText(status));
            } else {
                showOptions(components, data.getString(NfcPayment.CURRENT), status);
            }
            return true;
        }));
        Log.i(NfcPayment.TAG, "Settings requesting NFC list");
        try {
            context.sendBroadcast(new Intent(NfcPayment.QUERY).setPackage(NfcPayment.PACKAGE)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra(NfcPayment.REPLY, pending));
        } catch (RuntimeException error) {
            Log.w(NfcPayment.TAG, "NFC list broadcast failed", error);
        }
        handler.postDelayed(() -> {
            if (version != queryVersion || !isResumed()) return;
            try {
                Log.i(NfcPayment.TAG, "Requesting NFC list via provider");
                NfcPaymentQuery.request(context, pending);
            } catch (RuntimeException error) {
                Log.w(NfcPayment.TAG, "NFC list fallback failed", error);
            }
        }, 800);
        handler.postDelayed(() -> {
            if (version != queryVersion || !isResumed()) return;
            cancelQuery();
            boolean active = PrefsBridge.getBoolean("allow_hook", false)
                && PrefsBridge.getBoolean("framework_api_allow_hook", true);
            int status = active ? NfcPayment.NO_RESPONSE : NfcPayment.MODULE_DISABLED;
            Log.w(NfcPayment.TAG, "NFC list timed out, status=" + status);
            showFailure(errorText(status));
        }, 3500);
    }

    private static int errorText(int status) {
        return switch (status) {
            case NfcPayment.REGISTRY_FAILED -> R.string.nfc_payment_registry_error;
            case NfcPayment.SETTINGS_FAILED -> R.string.nfc_payment_settings_error;
            case NfcPayment.OBSERVER_FAILED -> R.string.nfc_payment_observer_error;
            case NfcPayment.MODULE_DISABLED -> R.string.nfc_payment_module_disabled;
            case NfcPayment.NFC_DISABLED -> R.string.nfc_payment_nfc_disabled;
            case NfcPayment.TASKS_FAILED -> R.string.nfc_payment_tasks_error;
            default -> R.string.nfc_payment_unavailable;
        };
    }

    private void showFailure(int summary) {
        preset.setSummary(getString(R.string.nfc_payment_retry, getString(summary)));
        preset.setEnabled(true);
        preset.setOnPreferenceClickListener(pref -> {
            query();
            return true;
        });
    }

    private boolean change(Object enabled, boolean canEnable) {
        if (Boolean.TRUE.equals(enabled) && !canEnable) return false;
        // Check listener registration after the preference reaches the NFC process.
        handler.postDelayed(this::query, 650);
        return true;
    }

    private void showOptions(List<String> components, String current, int status) {
        boolean ready = status == NfcPayment.OK;
        if (!ready) autoPayment.setSummary(errorText(status));
        CharSequence[] labels = new CharSequence[components.size()];
        for (int i = 0; i < components.size(); i++) {
            labels[i] = label(components.get(i));
        }
        String value = PrefsBridge.getString(NfcPayment.PRESET, "");
        if (value.isEmpty() && components.contains(current)) {
            value = current;
            PrefsBridge.putString(NfcPayment.PRESET, value);
        }
        int selected = components.indexOf(value);
        preset.setSummary(selected < 0 ? getString(R.string.nfc_payment_choose) : labels[selected]);
        preset.setEnabled(true);
        autoPayment.setEnabled((ready && selected >= 0) || autoPayment.isChecked());
        autoPayment.setOnPreferenceChangeListener((pref, enabled) ->
            change(enabled, ready && components.contains(PrefsBridge.getString(NfcPayment.PRESET, ""))));
        preset.setOnPreferenceClickListener(pref -> {
            new AlertDialog.Builder(requireContext())
                .setTitle(R.string.nfc_payment_preset)
                .setItems(labels, (dialog, which) -> {
                    PrefsBridge.putString(NfcPayment.PRESET, components.get(which));
                    preset.setSummary(labels[which]);
                    autoPayment.setEnabled(ready || autoPayment.isChecked());
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
            return true;
        });
    }

    private CharSequence label(String value) {
        if (NfcPayment.ESE_WALLET.equals(value)) return getString(R.string.nfc_payment_wallet);
        ComponentName name = ComponentName.unflattenFromString(value);
        if (name == null) return value;
        PackageManager pm = requireContext().getPackageManager();
        try {
            CharSequence label = pm.getServiceInfo(name, PackageManager.ComponentInfoFlags.of(0)).loadLabel(pm);
            return label + "\n" + name.flattenToShortString();
        } catch (PackageManager.NameNotFoundException | RuntimeException missing) {
            return value;
        }
    }
}
