package com.sevtinge.hyperceiler.ui;

import static android.os.Process.killProcess;
import static android.os.Process.myPid;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.SUPPORT_FULL;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.SUPPORT_PARTIAL;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.getAndroidVersion;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.getHyperOSVersion;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.getSmallVersion;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.getVersionListText;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isVersionListed;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.os.MessageQueue;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.about.AboutPageFragment;
import com.sevtinge.hyperceiler.about.AboutSettingsFragment;
import com.sevtinge.hyperceiler.dashboard.base.ActivityCallback;
import com.sevtinge.hyperceiler.home.manager.PageDecorator;
import com.sevtinge.hyperceiler.home.safemode.AppCrashStore;
import com.sevtinge.hyperceiler.home.task.AppInitializer;
import com.sevtinge.hyperceiler.log.LogManager;
import com.sevtinge.hyperceiler.log.XposedLogLoader;
import com.sevtinge.hyperceiler.provision.activity.DefaultActivity;
import com.sevtinge.hyperceiler.provision.utils.ProvisionManager;
import com.sevtinge.hyperceiler.settings.SettingsFragment;
import com.sevtinge.hyperceiler.tab.HomeBaseActivity;
import com.sevtinge.hyperceiler.utils.LanguageHelper;
import com.sevtinge.hyperceiler.utils.NoticeProcessor;
import com.sevtinge.hyperceiler.utils.PersistConfig;
import com.sevtinge.hyperceiler.utils.XposedActivateHelper;

import java.util.ArrayList;
import java.util.List;

import fan.appcompat.app.AlertDialog;
import fan.preference.PreferenceFragment;
import fan.provision.OobeUtils;

public class HyperCeilerTabActivity extends HomeBaseActivity implements ActivityCallback,
    PreferenceFragment.OnPreferenceStartFragmentCallback {

    private boolean mIsUnsupportedVersionExiting;
    private boolean mPostFirstFrameDispatched;
    private final Handler mStartupHandler = new Handler(Looper.getMainLooper());
    private Runnable mPostFirstFrameFallback;
    private Runnable mPostFirstFrameDecorTask;
    private MessageQueue.IdleHandler mStartupIdleHandler;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LanguageHelper.wrapContext(newBase));
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (AppCrashStore.hasPendingCrash(this)) {
            startActivity(AppCrashStore.createIntent(this));
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        if (PersistConfig.isAprilFoolsThemeView) setTheme(R.style.HomePageAprilFoolsTheme);
        if (!OobeUtils.isProvisioned(this) && !OobeUtils.isDebugOobeMode(this)) {
            startActivity(new Intent(this, DefaultActivity.class));
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        if (!isVersionListed()) {
            showUnsupportedVersionDialog();
            return;
        }
        // Activity 启动阶段，仅执行首帧前必需的轻量 UI 初始化
        AppInitializer.initOnActivityCreate(this);
        schedulePostFirstFrameInit();

        ProvisionManager.setProvider(context -> {
            NoticeProcessor.NoticeResult result = NoticeProcessor.process(context);
            List<Integer> list = new ArrayList<>();
            if (result != null) {
                list.add(result.protocolVersion());
                list.add(result.privacyVersion());
            }
            return list;
        });
    }

    private void schedulePostFirstFrameInit() {
        mPostFirstFrameFallback = this::dispatchPostFirstFrameInit;
        mStartupHandler.postDelayed(mPostFirstFrameFallback, 350L);
        View decorView = getWindow() != null ? getWindow().getDecorView() : null;
        if (decorView != null) {
            mPostFirstFrameDecorTask = () -> {
                mPostFirstFrameDecorTask = null;
                if (mPostFirstFrameDispatched || isFinishing() || isDestroyed()) return;
                mStartupIdleHandler = () -> {
                    mStartupIdleHandler = null;
                    dispatchPostFirstFrameInit();
                    return false;
                };
                Looper.getMainLooper().getQueue().addIdleHandler(mStartupIdleHandler);
            };
            decorView.post(mPostFirstFrameDecorTask);
        } else {
            dispatchPostFirstFrameInit();
        }
    }

    private void removeStartupIdleHandler() {
        if (mStartupIdleHandler == null) return;
        Looper.getMainLooper().getQueue().removeIdleHandler(mStartupIdleHandler);
        mStartupIdleHandler = null;
    }

    private void dispatchPostFirstFrameInit() {
        if (mPostFirstFrameDispatched || isFinishing() || isDestroyed()) {
            return;
        }
        mPostFirstFrameDispatched = true;
        if (mPostFirstFrameFallback != null) {
            mStartupHandler.removeCallbacks(mPostFirstFrameFallback);
            mPostFirstFrameFallback = null;
        }
        removeStartupIdleHandler();
        // 只有首页打开后才导入日志，后台读取配置时不执行。
        LogManager.init(this, null, () -> XposedLogLoader.syncLogsToDatabaseSync(this));
        AppInitializer.initOnActivityPostFirstFrame(this);
    }

    @Override
    public boolean onPreferenceStartFragment(@NonNull PreferenceFragmentCompat caller, @NonNull Preference pref) {
        if (caller instanceof SettingsFragment || caller instanceof AboutPageFragment || caller instanceof AboutSettingsFragment) {
            onStartSubSettingsForArguments(this, pref, false);
            return true;
        }
        return false;
    }

    @Override
    public void onResume() {
        super.onResume();
        PageDecorator.onResume();
        XposedActivateHelper.init(this);
    }

    @Override
    protected void onPause() {
        XposedActivateHelper.clear(this);
        super.onPause();
        PageDecorator.onPause();
    }

    @Override
    public void onDestroy() {
        mStartupHandler.removeCallbacksAndMessages(null);
        mPostFirstFrameFallback = null;
        if (mPostFirstFrameDecorTask != null && getWindow() != null) {
            getWindow().getDecorView().removeCallbacks(mPostFirstFrameDecorTask);
            mPostFirstFrameDecorTask = null;
        }
        removeStartupIdleHandler();
        XposedActivateHelper.clear(this);
        super.onDestroy();
    }

    private void showUnsupportedVersionDialog() {
        String versionText = getString(
            R.string.homepage_unsupported_version_current,
            getAndroidVersion(),
            formatHyperOsVersion()
        );
        String supportedVersionText = getVersionListText(SUPPORT_FULL);
        String partialSupportedVersionText = getVersionListText(SUPPORT_PARTIAL);
        if (!partialSupportedVersionText.isEmpty()) {
            supportedVersionText = supportedVersionText.isEmpty()
                ? partialSupportedVersionText
                : supportedVersionText + "\n" + partialSupportedVersionText;
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
            .setCancelable(false)
            .setTitle(R.string.warn)
            .setMessage(getString(R.string.homepage_unsupported_version_message, versionText, supportedVersionText))
            .setPositiveButton(R.string.exit, (d, which) -> exitForUnsupportedVersion())
            .create();

        dialog.show();

        final var button = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (button == null) {
            exitForUnsupportedVersion();
            return;
        }

        button.setText(getString(R.string.exit) + " (30)");

        new CountDownTimer(30_000L, 1_000L) {
            @Override
            public void onTick(long millisUntilFinished) {
                button.setText(getString(R.string.exit) + " (" + (millisUntilFinished / 1000L) + ")");
            }

            @Override
            public void onFinish() {
                if (!isFinishing() && !isDestroyed()) {
                    dialog.dismiss();
                }
                exitForUnsupportedVersion();
            }
        }.start();
    }

    private String formatHyperOsVersion() {
        float smallVersion = getSmallVersion();
        if (smallVersion > 0f) {
            return String.valueOf(smallVersion);
        }
        return String.valueOf(getHyperOSVersion());
    }

    private void exitForUnsupportedVersion() {
        if (mIsUnsupportedVersionExiting) {
            return;
        }
        mIsUnsupportedVersionExiting = true;
        finishAffinity();
        killProcess(myPid());
    }
}
