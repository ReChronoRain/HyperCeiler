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

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;

import androidx.preference.Preference;
import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.common.utils.NfcPayment;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.prefs.RecommendPreference;

import java.util.List;

import fan.appcompat.app.AlertDialog;

public class NfcFragment extends DashboardFragment {

    private SwitchPreference autoPayment;
    private Preference preset;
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
        if (autoPayment == null || preset == null) return;
        int version = ++queryVersion;
        autoPayment.setOnPreferenceChangeListener((pref, value) -> !Boolean.TRUE.equals(value));
        autoPayment.setEnabled(autoPayment.isChecked());
        preset.setEnabled(false);
        Intent intent = new Intent(NfcPayment.QUERY).setPackage("com.android.nfc")
            .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY);
        requireContext().sendOrderedBroadcast(intent, null, new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                if (version != queryVersion || !isResumed()) return;
                Bundle data = getResultCode() == Activity.RESULT_OK ? getResultExtras(false) : null;
                List<String> components = data == null ? null : data.getStringArrayList(NfcPayment.COMPONENTS);
                if (components == null || components.isEmpty()) {
                    preset.setSummary(components == null ? R.string.nfc_payment_unavailable : R.string.nfc_payment_empty);
                    return;
                }
                showOptions(components, data.getString(NfcPayment.CURRENT));
            }
        }, null, Activity.RESULT_CANCELED, null, null);
    }

    private void showOptions(List<String> components, String current) {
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
        autoPayment.setEnabled(selected >= 0 || autoPayment.isChecked());
        autoPayment.setOnPreferenceChangeListener((pref, enabled) ->
            !Boolean.TRUE.equals(enabled) || components.contains(PrefsBridge.getString(NfcPayment.PRESET, "")));
        preset.setOnPreferenceClickListener(pref -> {
            new AlertDialog.Builder(requireContext())
                .setTitle(R.string.nfc_payment_preset)
                .setItems(labels, (dialog, which) -> {
                    PrefsBridge.putString(NfcPayment.PRESET, components.get(which));
                    preset.setSummary(labels[which]);
                    autoPayment.setEnabled(true);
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
        } catch (PackageManager.NameNotFoundException missing) {
            return value;
        }
    }
}
