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
package com.sevtinge.hyperceiler.hooker.home;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion;
import static com.sevtinge.hyperceiler.sub.SubPickerActivity.ALL_APPS_MODE;

import android.content.Intent;
import android.widget.Toast;

import androidx.preference.Preference;
import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.common.utils.PrefsDataStore;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.HomeRecentsHapticOS4;
import com.sevtinge.hyperceiler.sub.SubPickerActivity;

import java.util.Map;

import fan.preference.DropDownPreference;
import fan.preference.SeekBarPreferenceCompat;

public class HomeRecentSettings extends DashboardFragment {

    Preference mHideRecentCard;
    SeekBarPreferenceCompat mTaskViewHeight;
    SwitchPreference mShowLaunch;
    SwitchPreference mHideWorldCirculate;
    SwitchPreference mHideFreeform;
    SwitchPreference mUnlockPin;
    SwitchPreference mShowMenInfo;
    SwitchPreference mHideCleanIcon;
    SwitchPreference mNotHideCleanIcon;
    SwitchPreference mFixCardTitlePadding;
    private static final String HIDE_CLEAR = "prefs_key_home_layout_recents_hide_clear";
    private static final String DISABLE_CLEAR = "prefs_key_home_layout_recents_no_clear";

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.home_recent;
    }

    /**
     * 澎湃 OS 4 最近任务页的开关默认关闭。初始化时框架还会用相反的默认值判断是否需要保存。
     * 仅在加载本页期间统一缺省读数，避免尚未设置的开关被写入，退出或异常时恢复原存储。
     */
    @Override
    public void setPreferencesFromResource(int resId, String rootKey) {
        var manager = getPreferenceManager();
        var store = manager.getPreferenceDataStore();
        boolean standardStore = store != null && store.getClass() == PrefsDataStore.class;
        if (resId != R.xml.home_recent || !isHyperOSVersion(4f) || !standardStore) {
            super.setPreferencesFromResource(resId, rootKey);
            return;
        }

        manager.setPreferenceDataStore(new PrefsDataStore() {
            @Override
            public boolean getBoolean(String key, boolean defValue) {
                return super.getBoolean(key, false);
            }
        });
        try {
            super.setPreferencesFromResource(resId, rootKey);
        } finally {
            manager.setPreferenceDataStore(store);
        }
    }

    @Override
    public void initPrefs() {
        initHapticEffects();
        findPreference("home_recent_haptic_category").setVisible(isHyperOSVersion(4f));
        SwitchPreference scrollHaptic=findPreference("prefs_key_home_recent_card_haptic");
        SwitchPreference closeHaptic=findPreference("prefs_key_home_recent_card_close_haptic");
        Preference hapticStrength=findPreference("prefs_key_home_recent_card_haptic_strength");
        hapticStrength.setEnabled(scrollHaptic.isChecked()||closeHaptic.isChecked());
        scrollHaptic.setOnPreferenceChangeListener((preference,value)->{
            hapticStrength.setEnabled((Boolean)value||closeHaptic.isChecked());return true;
        });
        closeHaptic.setOnPreferenceChangeListener((preference,value)->{
            hapticStrength.setEnabled((Boolean)value||scrollHaptic.isChecked());return true;
        });
        mShowLaunch = findPreference("prefs_key_home_recent_show_launch");
        mHideWorldCirculate = findPreference("prefs_key_home_recent_hide_world_circulate");
        mHideFreeform = findPreference("prefs_key_home_recent_hide_freeform");
        mUnlockPin = findPreference("prefs_key_home_recent_unlock_pin");
        mHideRecentCard = findPreference("prefs_key_home_recent_hide_card");
        mTaskViewHeight = findPreference("prefs_key_home_recent_task_view_height");
        mShowMenInfo = findPreference("prefs_key_home_recent_show_memory_info");
        mHideCleanIcon = findPreference("prefs_key_home_recent_hide_clean_up");
        mNotHideCleanIcon = findPreference("prefs_key_always_show_clean_up");
        mFixCardTitlePadding = findPreference("prefs_key_home_recent_fix_card_title_padding");

        // Both switches are read while the launcher builds a card header, so an already built
        // card keeps its old header until it is rebuilt. Re-entering the recents view rebuilds
        // the cards, which is why the summaries ask for that instead of a launcher restart.
        SwitchPreference hideText = findPreference("prefs_key_home_recent_hide_text");
        hideText.setVisible(isHyperOSVersion(4f));
        mTaskViewHeight.setVisible(isPad());
        mShowMenInfo.setVisible(isPad());
        mFixCardTitlePadding.setVisible(!isPad());

        if (isHyperOSVersion(4f)) {
            mHideRecentCard.setSummary(R.string.home_recent_hide_card_os4_desc);
            // setFuncHint/setPreVisible also erase stored keys and replace descriptions.
            // OS4's temporary gate must be presentation-only.
            mUnlockPin.setVisible(false);
        } else if (isMoreHyperOSVersion(3f)) {
            setFuncHint(mShowLaunch, 1);
            setFuncHint(mHideWorldCirculate, isPad() ? 1 : 2);
            setFuncHint(mHideFreeform, 1);
            setPreVisible(mUnlockPin, false);
        }

        mHideRecentCard.setOnPreferenceClickListener(
                preference -> {
                    Intent intent = new Intent(getActivity(), SubPickerActivity.class);
                    intent.putExtra("mode", ALL_APPS_MODE);
                    intent.putExtra("key", preference.getKey());
                    startActivity(intent);
                    return true;
                }
        );

        if (isHyperOSVersion(4f)) {
            initClearActionForOS4();
        } else {
            // Preserve the original switch and dependency behavior on other OS versions.
            mHideCleanIcon.setOnPreferenceChangeListener((preference, o) -> {
                if (!(boolean) o) {
                    mNotHideCleanIcon.setChecked(false);
                }
                return true;
            });
        }
        HomeOS4AdaptationGate.apply(getPreferenceScreen(), getPreferenceScreenResId());
    }

    private HomeHapticEffectsDialog.Selection currentHapticEffect() {
        boolean custom=PrefsBridge.getBoolean("home_recent_card_haptic_custom",false);
        try {
            int value=custom?com.sevtinge.hyperceiler.libhook.provider.HomeRecentsHapticPrefs.effectId(
                PrefsBridge.getString("home_recent_card_haptic_effect_id","0"))
                :Integer.parseInt(PrefsBridge.getString("home_recent_card_haptic_type","0"));
            if(value<0||(!custom&&value>3))throw new NumberFormatException();
            return new HomeHapticEffectsDialog.Selection(custom,value);
        } catch(NumberFormatException invalid){return new HomeHapticEffectsDialog.Selection(false,0);}
    }

    private void previewHapticEffect(HomeHapticEffectsDialog.Selection selected) {
        var profile=new com.sevtinge.hyperceiler.libhook.provider.HomeRecentsHapticPrefs.Profile(true,true,
            selected.custom()?0:selected.value(),PrefsBridge.getInt("home_recent_card_haptic_strength",50),
            selected.custom(),selected.custom()?selected.value():0);
        if(!HomeRecentsHapticOS4.perform(requireContext().getApplicationContext(),profile,1))
            Toast.makeText(requireContext(),R.string.home_recent_card_haptic_preview_unavailable,Toast.LENGTH_SHORT).show();
    }

    private void initHapticEffects() {
        Preference picker=findPreference("home_recent_haptic_effects");
        picker.setSummary(HomeHapticEffectsDialog.summary(requireContext(),currentHapticEffect()));
        new Thread(()->{
            HomeHapticEffectCatalog.load();
            new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
                if(isAdded())picker.setSummary(HomeHapticEffectsDialog.summary(requireContext(),currentHapticEffect()));
            });
        },"HomeHapticNames").start();
        picker.setOnPreferenceClickListener(preference->{
            HomeHapticEffectsDialog.show(requireContext(),currentHapticEffect(),this::previewHapticEffect,selected->{
                // Prepare the selected mode's value first, then switch modes. Existing
                // preference keys and both native/configuration consumers remain intact.
                if(selected.custom()){
                    PrefsBridge.putString("home_recent_card_haptic_effect_id",String.valueOf(selected.value()));
                }else{
                    PrefsBridge.putString("home_recent_card_haptic_type",String.valueOf(selected.value()));
                }
                PrefsBridge.putBoolean("home_recent_card_haptic_custom",selected.custom());
                picker.setSummary(HomeHapticEffectsDialog.summary(requireContext(),selected));
            });
            return true;
        });
    }

    private void initClearActionForOS4() {
        mHideCleanIcon.setVisible(false);
        mNotHideCleanIcon.setVisible(false);
        DropDownPreference action = findPreference("prefs_key_home_recent_clear_action_os4");
        action.setVisible(true);

        // Display the existing native flags; no third persisted mode or provider/ABI migration.
        // If an older installation has both flags on, native behavior already prioritizes disable.
        Map<String, ?> values = PrefsBridge.getAll();
        boolean hidden = Boolean.TRUE.equals(values.get(HIDE_CLEAR));
        boolean disabled = Boolean.TRUE.equals(values.get(DISABLE_CLEAR));
        action.setValue(disabled ? "2" : hidden ? "1" : "0");
        action.setOnPreferenceChangeListener((preference, value) -> {
            if (!(value instanceof String mode)) return false;
            // Clear the incompatible flag first so a refresh cannot observe two enabled modes.
            switch (mode) {
                case "0" -> {
                    PrefsBridge.putBoolean(HIDE_CLEAR, false);
                    PrefsBridge.putBoolean(DISABLE_CLEAR, false);
                }
                case "1" -> {
                    PrefsBridge.putBoolean(DISABLE_CLEAR, false);
                    PrefsBridge.putBoolean(HIDE_CLEAR, true);
                }
                case "2" -> {
                    PrefsBridge.putBoolean(HIDE_CLEAR, false);
                    PrefsBridge.putBoolean(DISABLE_CLEAR, true);
                }
                default -> { return false; }
            }
            return true;
        });
    }
}
