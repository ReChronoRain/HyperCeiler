package com.sevtinge.hyperceiler.common.utils;

import android.content.Context;

import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

public class PrefsConfigurator {

    public static void setup(PreferenceFragmentCompat fragment) {
        fragment.getPreferenceManager().setPreferenceDataStore(new PrefsDataStore());
    }

    public static void reset(PreferenceFragmentCompat fragment, int xmlResId) {
        Context context = fragment.requireContext();
        context.getSharedPreferences(PrefsBridge.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply();
        performReset(fragment, xmlResId);
    }

    /** 载入本页默认值并重建设置列表，保留其他页面的配置。 */
    public static void performReset(PreferenceFragmentCompat fragment, int currentXmlId) {
        Context context = fragment.requireContext();
        PreferenceManager.setDefaultValues(context, PrefsBridge.PREFS_NAME, Context.MODE_PRIVATE, currentXmlId, true);

        fragment.setPreferenceScreen(null);
        fragment.addPreferencesFromResource(currentXmlId);
        Os4FeatureStatus.apply(fragment.getPreferenceScreen());
    }
}
