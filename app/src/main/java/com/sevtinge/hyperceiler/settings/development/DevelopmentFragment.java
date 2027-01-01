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
package com.sevtinge.hyperceiler.settings.development;

import static com.sevtinge.hyperceiler.common.log.LogStatusManager.fixLSPosedLogService;
import static com.sevtinge.hyperceiler.common.utils.ShellUtils.rootExecCmd;

import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.preference.Preference;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.SettingsPreferenceFragment;
import com.sevtinge.hyperceiler.provision.activity.DefaultActivity;
import com.sevtinge.hyperceiler.utils.DialogHelper;

import java.util.concurrent.CompletableFuture;

import fan.appcompat.app.AlertDialog;
import fan.provision.OobeUtils;

public class DevelopmentFragment extends SettingsPreferenceFragment implements Preference.OnPreferenceClickListener {

    Preference mCmdR;
    Preference mDeleteAllDexKitCache;
    Preference mFixLsposedLog;
    Preference mClearAppProperties;
    Preference mOobe;

    @Override
    public int getPreferenceScreenResId() {
        return com.sevtinge.hyperceiler.R.xml.prefs_development;
    }

    @Override
    public void initPrefs() {
        mCmdR = findPreference("prefs_key_development_cmd_r");
        mDeleteAllDexKitCache = findPreference("prefs_key_development_delete_all_dexkit_cache");
        mFixLsposedLog = findPreference("prefs_key_development_fix_lsposed_log");
        mClearAppProperties = findPreference("prefs_key_development_clear_app_properties");
        mOobe = findPreference("prefs_key_development_oobe");

        mCmdR.setOnPreferenceClickListener(this);
        mDeleteAllDexKitCache.setOnPreferenceClickListener(this);
        mFixLsposedLog.setOnPreferenceClickListener(this);
        mClearAppProperties.setOnPreferenceClickListener(this);
        mOobe.setOnPreferenceClickListener(this);
    }

    private void requestCacheReset(Preference preference) {
        if (!preference.isEnabled()) return;
        View page = requireView();
        preference.setEnabled(false);
        // 在后台提交清理请求。各应用重启后才会重建自己的缓存。
        CompletableFuture.supplyAsync(PrefsBridge::requestDexKitCacheReset)
            .whenCompleteAsync((sent, error) -> {
                preference.setEnabled(true);
                if (getView() != page || !isResumed()) return;
                int message = error == null && Boolean.TRUE.equals(sent)
                    ? R.string.delete_all_dexkit_cache_scheduled : R.string.failed;
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
            }, requireContext().getMainExecutor());
    }

    @Override
    public boolean onPreferenceClick(@NonNull Preference preference) {
        switch (preference.getKey()) {
            case "prefs_key_development_cmd_r" ->
                    showInDialog(command -> showOutDialog(rootExecCmd(command)));
            case "prefs_key_development_delete_all_dexkit_cache" ->
                    DialogHelper.showDialog(requireActivity(), R.string.warn, R.string.delete_all_dexkit_cache_desc,
                            (dialog, which) -> requestCacheReset(preference));
            case "prefs_key_development_fix_lsposed_log" -> {
                String fixReturn = fixLSPosedLogService();
                if (fixReturn.equals("SUCCESS")) {
                    Toast.makeText(getActivity(), R.string.success, Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(getActivity(), getString(R.string.failed) + ": " + fixReturn, Toast.LENGTH_LONG).show();
                }
            }
            case "prefs_key_development_clear_app_properties" -> {
                DialogHelper.showDialog(getActivity(), com.sevtinge.hyperceiler.core.R.string.warn, R.string.clear_app_properties_desc, (dialog, which) -> {
                    rootExecCmd("resetprop -p --delete persist.hyperceiler.log.level");
                    rootExecCmd("resetprop -p --delete persist.service.hyperceiler.crash.report");
                    rootExecCmd("resetprop -p --delete persist.hyperceiler.crash.report");
                    Toast.makeText(getActivity(), R.string.clear_app_properties_success, Toast.LENGTH_LONG).show();
                });
            }
            case "prefs_key_development_oobe" -> {
                Intent intent = new Intent(requireContext(), DefaultActivity.class);
                intent.putExtra(OobeUtils.EXTRA_DEBUG_OOBE, true);
                startActivity(intent);
            }
        }
        return true;
    }

    private void showInDialog(DevelopmentKillFragment.EditDialogCallback callback) {
        View view = LayoutInflater.from(getActivity()).inflate(R.layout.edit_dialog, null);
        EditText input = view.findViewById(R.id.title);

        AlertDialog dialog = new AlertDialog.Builder(requireActivity())
                .setTitle("# root@HyperCeiler > Input")
                .setView(view)
                .setCancelable(false)
                .setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(android.R.string.cancel, (d, w) -> d.dismiss())
                .create();

        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String userInput = input.getText().toString().trim();
            if (userInput.isEmpty()) {
                dialog.dismiss();
                showInDialog(callback);
            } else {
                callback.onInputReceived(userInput);
                dialog.dismiss();
            }
        }));

        dialog.show();
    }

    private void showOutDialog(String show) {
        new AlertDialog.Builder(requireActivity())
                .setCancelable(false)
                .setTitle("# root@HyperCeiler > Output")
                .setMessage(show)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }
}
