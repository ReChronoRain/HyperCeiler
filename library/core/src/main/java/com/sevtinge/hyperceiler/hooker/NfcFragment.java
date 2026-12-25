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
import android.content.pm.PackageItemInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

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

    private static final long RECHECK_DELAY_MS = 650;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable reload = this::loadOptions;
    private SwitchPreference autoPayment;
    private Preference preset;
    private NfcPaymentQuery pending;
    private List<String> selectable = List.of();

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.nfc;
    }

    @Override
    public void initPrefs() {
        autoPayment = findPreference(NfcPayment.ENABLED);
        preset = findPreference(NfcPayment.PRESET);
        if (autoPayment != null) {
            autoPayment.setOnPreferenceChangeListener((pref, enabled) -> {
                // Always permit disabling, even if a query failed or the preset disappeared.
                if (Boolean.TRUE.equals(enabled) && !hasPreset()) return false;
                handler.removeCallbacks(reload);
                handler.postDelayed(reload, RECHECK_DELAY_MS);
                return true;
            });
        }

        Bundle args = new Bundle();
        args.putString(":settings:fragment_args_key", "prefs_key_tsmclient_auto_nfc");
        args.putInt(":settings:fragment_resId", R.xml.tsmclient);
        RecommendPreference recommend = new RecommendPreference(requireContext());
        getPreferenceScreen().addPreference(recommend);
        recommend.addRecommendView(getString(com.sevtinge.hyperceiler.libhook.R.string.tsmclient_auto_nfc),
            null, DashboardFragment.class, args, com.sevtinge.hyperceiler.libhook.R.string.tsmclient);
    }

    @Override
    public void onResume() {
        super.onResume();
        loadOptions();
    }

    @Override
    public void onPause() {
        cancelQuery();
        super.onPause();
    }

    private void cancelQuery() {
        handler.removeCallbacks(reload);
        if (pending != null) pending.cancel();
        pending = null;
    }

    private void loadOptions() {
        if (autoPayment == null || preset == null) return;
        cancelQuery();
        selectable = List.of();
        autoPayment.setEnabled(autoPayment.isChecked());
        autoPayment.setSummary(R.string.nfc_auto_payment_desc);
        preset.setSummary(R.string.nfc_payment_loading);
        preset.setEnabled(false);
        pending = NfcPaymentQuery.request(requireContext(), this::showOptions);
    }

    private boolean hasPreset() {
        return selectable.contains(PrefsBridge.getString(NfcPayment.PRESET, ""));
    }

    private static int errorText(int status) {
        return switch (status) {
            case NfcPayment.REGISTRY_FAILED -> R.string.nfc_payment_registry_error;
            case NfcPayment.SETTINGS_FAILED -> R.string.nfc_payment_settings_error;
            case NfcPayment.OBSERVER_FAILED -> R.string.nfc_payment_observer_error;
            case NfcPayment.NFC_MISSING -> R.string.nfc_payment_missing;
            case NfcPayment.NO_RESPONSE -> PrefsBridge.getBoolean("allow_hook", false)
                && PrefsBridge.getBoolean("framework_api_allow_hook", true)
                ? R.string.nfc_payment_unavailable : R.string.nfc_payment_module_disabled;
            case NfcPayment.NFC_DISABLED -> R.string.nfc_payment_nfc_disabled;
            case NfcPayment.TASKS_FAILED -> R.string.nfc_payment_tasks_error;
            default -> R.string.nfc_payment_unavailable;
        };
    }

    private void showFailure(int summary) {
        preset.setSummary(getString(R.string.nfc_payment_retry, getString(summary)));
        preset.setEnabled(true);
        preset.setOnPreferenceClickListener(pref -> {
            loadOptions();
            return true;
        });
    }

    private void showOptions(int status, List<String> components, String current) {
        pending = null;
        if (!isResumed()) return;
        if (components.isEmpty()) {
            showFailure(status == NfcPayment.OK ? R.string.nfc_payment_empty : errorText(status));
            return;
        }
        if (status == NfcPayment.OK) selectable = components;
        else autoPayment.setSummary(errorText(status));
        CharSequence[] labels = new CharSequence[components.size()];
        for (int i = 0; i < components.size(); i++) {
            labels[i] = appLabel(components.get(i));
        }
        if (PrefsBridge.getString(NfcPayment.PRESET, "").isEmpty()
            && current != null && components.contains(current)) {
            PrefsBridge.putString(NfcPayment.PRESET, current);
        }
        preset.setEnabled(true);
        updatePreset(components, labels);
        preset.setOnPreferenceClickListener(pref -> {
            new AlertDialog.Builder(requireContext())
                .setTitle(R.string.nfc_payment_preset)
                .setItems(labels, (dialog, which) -> {
                    PrefsBridge.putString(NfcPayment.PRESET, components.get(which));
                    updatePreset(components, labels);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
            return true;
        });
    }

    private void updatePreset(List<String> components, CharSequence[] labels) {
        int selected = components.indexOf(PrefsBridge.getString(NfcPayment.PRESET, ""));
        preset.setSummary(selected < 0 ? getString(R.string.nfc_payment_choose) : labels[selected]);
        autoPayment.setEnabled(autoPayment.isChecked() || (selected >= 0 && !selectable.isEmpty()));
    }

    private String appLabel(String value) {
        String unknown = getString(R.string.nfc_payment_unknown_app);
        ComponentName service = ComponentName.unflattenFromString(value);
        if (service == null) return unknown;
        PackageManager pm = requireContext().getPackageManager();
        try {
            // Wallets hosted by the system NFC app have their own service labels.
            String pkg = service.getPackageName();
            PackageItemInfo item = NfcPayment.PACKAGE.equals(pkg)
                ? pm.getServiceInfo(service, PackageManager.ComponentInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS))
                : pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0));
            String label = item.loadLabel(pm).toString().trim();
            return label.isEmpty() || label.equals(pkg) || label.equals(item.name) ? unknown : label;
        } catch (PackageManager.NameNotFoundException | RuntimeException missing) {
            return unknown;
        }
    }
}
