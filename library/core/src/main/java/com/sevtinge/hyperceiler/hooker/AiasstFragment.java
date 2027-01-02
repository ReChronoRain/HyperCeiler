package com.sevtinge.hyperceiler.hooker;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.preference.SwitchPreference;

import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.utils.DialogHelper;

public class AiasstFragment extends DashboardFragment {

    SwitchPreference mSplitTranslation;

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.aiasst;
    }

    @Override
    protected void showQuickRestartDialog(@NonNull Activity activity, @NonNull String packageName) {
        // 字幕和分屏由小爱翻译加载，屏幕翻译开关由超级小爱进程读取。关闭开关也需要重载。
        String labels = getString(R.string.aiasst) + " / " + getString(R.string.voiceassist);
        DialogHelper.showRestartDialog(activity, labels, new String[]{packageName, "com.miui.voiceassist"});
    }

    @Override
    public void initPrefs() {
        mSplitTranslation = findPreference("prefs_key_aiasst_unlock_split_screen_translation");

        setFuncHints("com.xiaomi.aiasst.vision",
            rule(mSplitTranslation, APP_HINT_UNSUPPORTED, APP_MATCH_OUT_OF_RANGE, atMost(540110140))
        );
    }
}
