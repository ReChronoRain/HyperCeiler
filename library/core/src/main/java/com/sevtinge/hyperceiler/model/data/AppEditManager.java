package com.sevtinge.hyperceiler.model.data;

import android.widget.TextView;

import com.sevtinge.hyperceiler.callback.IEditCallback;
import com.sevtinge.hyperceiler.common.log.AndroidLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public class AppEditManager implements IEditCallback {
    private static final String RANDOM_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final String SEPARATOR = "฿";

    private final String mKey;
    private Set<String> mSelectedApps;
    private final List<AppArrayList> mAppLists = new ArrayList<>();
    private final Random mRandom = new Random();

    public AppEditManager(String key) {
        mKey = key;
        loadFromSharedPreferences();
    }

    public String getEdit(String packageName) {
        if (packageName == null || packageName.isEmpty()) return "";

        String prefix = packageName + SEPARATOR;
        for (String edit : mSelectedApps) {
            int end = titleEnd(edit, prefix);
            if (end > prefix.length()) {
                String editText = edit.substring(prefix.length(), end);
                updateAppListEdit(packageName, editText);
                return editText;
            }
        }
        return "";
    }

    // Match the complete package field and retain any separator inside the title.
    private static int titleEnd(String record, String prefix) {
        return record != null && record.startsWith(prefix) ? record.lastIndexOf(SEPARATOR) : -1;
    }

    public void addOrUpdateApp(AppData appData, TextView appNameView) {
        if (appData == null || appNameView == null) return;

        for (AppArrayList appList : mAppLists) {
            if (appList.mPackageName.equals(appData.packageName)) {
                if (appList.mAppName != appNameView) {
                    appList.mAppName = appNameView;
                }
                return;
            }
        }
        mAppLists.add(new AppArrayList(appData.packageName, null, appNameView));
    }

    @Override
    public void editCallback(String label, String packageName, String newEdit) {
        if (packageName == null || packageName.isEmpty() || newEdit == null) return;

        AppArrayList targetApp = findAppByPackageName(packageName);
        if (targetApp != null) {
            if (newEdit.equals(label)) {
                targetApp.mEdit = null;
                if (targetApp.mAppName != null) {
                    targetApp.mAppName.setText(label);
                }
                updateEditInStorage(packageName, null);
            } else {
                targetApp.mEdit = newEdit;
                if (targetApp.mAppName != null) {
                    targetApp.mAppName.setText(newEdit);
                }
                updateEditInStorage(packageName, newEdit);
            }
        }
    }

    private AppArrayList findAppByPackageName(String packageName) {
        for (AppArrayList app : mAppLists) {
            if (app.mPackageName.equals(packageName)) {
                return app;
            }
        }
        return null;
    }

    private void updateAppListEdit(String packageName, String editText) {
        for (AppArrayList app : mAppLists) {
            if (app.mPackageName.equals(packageName)) {
                app.mEdit = editText;
                break;
            }
        }
    }

    private void updateEditInStorage(String packageName, String newEdit) {
        // Rows may not have been bound when getEdit ran. Replace every matching record
        // in one write, including duplicates left by older versions.
        String prefix = packageName + SEPARATOR;
        mSelectedApps.removeIf(record -> titleEnd(record, prefix) >= prefix.length());
        if (newEdit != null) {
            mSelectedApps.add(prefix + newEdit + SEPARATOR + generateRandomString(5));
        }
        saveToSharedPreferences();
    }

    private void loadFromSharedPreferences() {
        try {
            mSelectedApps = new LinkedHashSet<>(PrefsBridge.getStringSet(mKey));
        } catch (Exception e) {
            AndroidLog.e("AppEditManager", "loadFromSharedPreferences failed", e);
            mSelectedApps = new LinkedHashSet<>();
        }
    }

    private void saveToSharedPreferences() {
        try {
            PrefsBridge.putByApp(mKey, new LinkedHashSet<>(mSelectedApps));
        } catch (Exception e) {
            AndroidLog.e("AppEditManager", "saveToSharedPreferences failed", e);
        }
    }

    private String generateRandomString(int length) {
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(RANDOM_CHARS.charAt(mRandom.nextInt(RANDOM_CHARS.length())));
        }
        return sb.toString();
    }

    public static class AppArrayList {
        public String mPackageName;
        public String mEdit;
        public TextView mAppName;

        public AppArrayList(String packageName, String edit, TextView appName) {
            mPackageName = packageName;
            mEdit = edit;
            mAppName = appName;
        }
    }
}
