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
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.viewpager.widget.ViewPagerCompat;

import com.sevtinge.hyperceiler.common.utils.Os4Appearance;
import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.about.AboutPageFragment;
import com.sevtinge.hyperceiler.about.AboutSettingsFragment;
import com.sevtinge.hyperceiler.common.log.AndroidLog;
import com.sevtinge.hyperceiler.common.utils.AppSettingsStore;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.common.utils.shell.IResult;
import com.sevtinge.hyperceiler.dashboard.base.ActivityCallback;
import com.sevtinge.hyperceiler.home.HomePageFragment;
import com.sevtinge.hyperceiler.home.safemode.AppCrashStore;
import com.sevtinge.hyperceiler.home.IconTitleLoader;
import com.sevtinge.hyperceiler.home.adapter.HomeContentAdapter;
import com.sevtinge.hyperceiler.home.manager.PageDecorator;
import com.sevtinge.hyperceiler.home.task.AppInitializer;
import com.sevtinge.hyperceiler.log.LogManager;
import com.sevtinge.hyperceiler.log.XposedLogLoader;
import com.sevtinge.hyperceiler.home.widget.NavigationStyle;
import com.sevtinge.hyperceiler.home.widget.SwitchManager;
import com.sevtinge.hyperceiler.home.widget.SwitchMediator;
import com.sevtinge.hyperceiler.provision.activity.DefaultActivity;
import com.sevtinge.hyperceiler.provision.utils.NoticeProvider;
import com.sevtinge.hyperceiler.provision.utils.ProvisionManager;
import com.sevtinge.hyperceiler.settings.SettingsFragment;
import com.sevtinge.hyperceiler.settings.SettingsPageFragment;
import com.sevtinge.hyperceiler.utils.NoticeProcessor;
import com.sevtinge.hyperceiler.utils.PersistConfig;
import com.sevtinge.hyperceiler.utils.XposedActivateHelper;

import java.util.ArrayList;
import java.util.List;

import fan.appcompat.app.AlertDialog;
import fan.appcompat.app.AppCompatActivity;
import fan.preference.PreferenceFragment;
import fan.provider.Settings;
import fan.provision.OobeUtils;
import fan.viewpager.widget.ViewPager;
import fan.viewpager2.widget.ViewPager2;

public class HomePageActivity extends AppCompatActivity
    implements ActivityCallback, IResult,
    PreferenceFragment.OnPreferenceStartFragmentCallback {

    private static final String STATE_CURRENT_PAGE = "home_current_page";

    public ViewPager mViewPager;
    public HomeContentAdapter mContentAdapter;

    public SwitchManager mSwitchManager;
    private boolean mIsUnsupportedVersionExiting;
    private boolean mPostFirstFrameDispatched;
    private boolean mLastFloatNavState;
    private final Handler mStartupHandler = new Handler(Looper.getMainLooper());
    private Runnable mPostFirstFrameFallback;
    private Runnable mPrewarmSettingsTask;
    private Runnable mPrewarmAboutTask;
    private Runnable mPostFirstFrameDecorTask;
    private final List<MessageQueue.IdleHandler> mStartupIdleHandlers = new ArrayList<>();

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(com.sevtinge.hyperceiler.utils.LanguageHelper.wrapContext(newBase));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        boolean os4Appearance = Os4Appearance.isActive(this);
        if (os4Appearance && PersistConfig.isAprilFoolsThemeView) {
            setTheme(R.style.HomePageAprilFoolsTheme);
            Os4Appearance.apply(this, false);
        }
        super.onCreate(savedInstanceState);
        if (AppCrashStore.hasPendingCrash(this)) {
            startActivity(AppCrashStore.createIntent(this));
            finish();
            overridePendingTransition(0, 0);
            return;
        }
        if (!os4Appearance && PersistConfig.isAprilFoolsThemeView) setTheme(R.style.HomePageAprilFoolsTheme);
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
        AppInitializer.initOnActivityCreate(this, this);
        setContentView(R.layout.activity_home);
        setupNavigation();
        restoreCurrentPage(savedInstanceState);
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

    private void setupNavigation() {
        View container = findViewById(R.id.container);
        if (Os4Appearance.isActive(this)) {
            androidx.lifecycle.ViewTreeLifecycleOwner.set(container, this);
            androidx.savedstate.ViewTreeSavedStateRegistryOwner.set(container, this);
        }
        mSwitchManager = new SwitchManager((android.view.ViewGroup) container);

        boolean isFloating = AppSettingsStore.isFloatNavEnabled(this);
        mLastFloatNavState = isFloating;

        NavigationStyle initialStyle = isFloating ? NavigationStyle.CAPSULE_ICON : NavigationStyle.BOTTOM_LABEL;
        mSwitchManager.addSwitchView(R.menu.bottom_nav_menu, initialStyle);

        // 后续变化通过 LiveData 监听
        LiveData<Boolean> isFloatNavEnabled = Settings.Global.getBooleanLiveData(
            this,
            AppSettingsStore.KEY_FLOAT_NAV,
            false
        );
        isFloatNavEnabled.observe(this, isEnabled -> {
            boolean enabled = Boolean.TRUE.equals(isEnabled);
            if (enabled == mLastFloatNavState
                && PrefsBridge.getBoolean(AppSettingsStore.PREF_FLOAT_NAV, !enabled) == enabled) {
                return;
            }
            mLastFloatNavState = enabled;
            // Hook/备份链路仍依赖 prefs，保持镜像同步。
            PrefsBridge.putByApp(AppSettingsStore.PREF_FLOAT_NAV, enabled);
            mSwitchManager.setFloatingStyle(enabled);
        });

        mViewPager = findViewById(R.id.vp_fragments);
        rebuildContentPages();
        mViewPager.addOnPageChangeListener(new ViewPagerCompat.OnPageChangeListener() {
            @Override
            public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {
                if (positionOffset > 0.02f && positionOffset < 0.98f) {
                    int target = position + 1;
                    if (target < mContentAdapter.getItemCount()) {
                        ensurePageContentLoaded(target);
                    }
                    if (position == 1) {
                        updateAboutTabVisibility(true);
                    }
                }
            }

            @Override
            public void onPageSelected(int position) {
                ensurePageContentLoaded(position);
                updateAboutTabVisibility(position == 2);
            }

            @Override
            public void onPageScrollStateChanged(int state) {
                if (state == ViewPagerCompat.SCROLL_STATE_IDLE && mViewPager != null) {
                    updateAboutTabVisibility(mViewPager.getCurrentItem() == 2);
                }
            }
        });
        new SwitchMediator(mSwitchManager, mViewPager, true).attach();
    }

    private void rebuildContentPages() {
        mContentAdapter = new HomeContentAdapter(this);
        mContentAdapter.addFragment(new HomePageFragment());
        mContentAdapter.addFragment(new SettingsPageFragment());
        mContentAdapter.addFragment(new AboutPageFragment());

        mViewPager.setAdapter(mContentAdapter);
        // 冷启动仅保留相邻 1 页空壳，切页后再提升到 2 以保留已加载页面，避免首帧同步构建全部 Tab。
        mViewPager.setOffscreenPageLimit(1);
    }

    @Nullable
    private Fragment getPageFragment(int position) {
        if (mContentAdapter == null || position < 0 || position >= mContentAdapter.getItemCount()) {
            return null;
        }
        Fragment tagged = getSupportFragmentManager().findFragmentByTag(mContentAdapter.getFragmentTag(position));
        return tagged != null ? tagged : mContentAdapter.getFragment(position);
    }

    private void ensurePageContentLoaded(int position) {
        if (mViewPager == null || mContentAdapter == null) {
            return;
        }
        if (position > 0 && mViewPager.getOffscreenPageLimit() < 2) {
            mViewPager.setOffscreenPageLimit(2);
        }
        Fragment fragment = getPageFragment(position);
        if (fragment instanceof SettingsPageFragment settingsPage) {
            settingsPage.ensureContentLoaded();
        } else if (fragment instanceof AboutPageFragment aboutPage) {
            aboutPage.ensureContentLoaded();
        }
    }

    private void updateAboutTabVisibility(boolean visible) {
        Fragment fragment = getPageFragment(2);
        if (fragment instanceof AboutPageFragment aboutPage) {
            aboutPage.setTabVisible(visible);
        }
    }

    private void scheduleSecondaryTabsPrewarm() {
        mPrewarmSettingsTask = () -> {
            mPrewarmSettingsTask = null;
            if (isFinishing() || isDestroyed()) {
                return;
            }
            enqueueStartupIdleTask(() -> ensurePageContentLoaded(1));
        };
        mStartupHandler.postDelayed(mPrewarmSettingsTask, 250L);

        mPrewarmAboutTask = () -> {
            mPrewarmAboutTask = null;
            if (isFinishing() || isDestroyed()) {
                return;
            }
            enqueueStartupIdleTask(() -> {
                ensurePageContentLoaded(2);
                if (mViewPager != null) {
                    updateAboutTabVisibility(mViewPager.getCurrentItem() == 2);
                }
            });
        };
        mStartupHandler.postDelayed(mPrewarmAboutTask, 550L);
    }

    private void schedulePostFirstFrameInit() {
        mPostFirstFrameFallback = this::dispatchPostFirstFrameInit;
        mStartupHandler.postDelayed(mPostFirstFrameFallback, 350L);
        View decorView = getWindow() != null ? getWindow().getDecorView() : null;
        if (decorView != null) {
            mPostFirstFrameDecorTask = () -> {
                mPostFirstFrameDecorTask = null;
                enqueueStartupIdleTask(this::dispatchPostFirstFrameInit);
            };
            decorView.post(mPostFirstFrameDecorTask);
        } else {
            dispatchPostFirstFrameInit();
        }
    }

    private void enqueueStartupIdleTask(Runnable task) {
        if (isFinishing() || isDestroyed()) return;
        MessageQueue.IdleHandler idleHandler = new MessageQueue.IdleHandler() {
            @Override
            public boolean queueIdle() {
                mStartupIdleHandlers.remove(this);
                if (!isFinishing() && !isDestroyed()) task.run();
                return false;
            }
        };
        mStartupIdleHandlers.add(idleHandler);
        Looper.getMainLooper().getQueue().addIdleHandler(idleHandler);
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
        if (mPrewarmSettingsTask != null) {
            mStartupHandler.removeCallbacks(mPrewarmSettingsTask);
            mPrewarmSettingsTask = null;
        }
        if (mPrewarmAboutTask != null) {
            mStartupHandler.removeCallbacks(mPrewarmAboutTask);
            mPrewarmAboutTask = null;
        }
        // Log health/import belongs to an explicit UI session, not Provider startup.
        LogManager.init(this, null, () -> XposedLogLoader.syncLogsToDatabaseSync(this));
        AppInitializer.initOnActivityPostFirstFrame(this, this);
        scheduleSecondaryTabsPrewarm();
    }

    public void reloadPagesForLanguageChange() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        // 首页应用名和页面上下文都依赖当前 locale，直接重建能避免旧 Context 残留。
        IconTitleLoader.clearLabelCache();
        recreate();
    }

    private void restoreCurrentPage(@Nullable Bundle savedInstanceState) {
        if (savedInstanceState == null || mViewPager == null) {
            return;
        }
        int currentItem = savedInstanceState.getInt(STATE_CURRENT_PAGE, 0);
        ensurePageContentLoaded(currentItem);
        updateAboutTabVisibility(currentItem == 2);
        mViewPager.setCurrentItem(currentItem, false);
        if (mSwitchManager != null) {
            mSwitchManager.setSelectedPosition(currentItem, false);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
    }

    public SwitchManager getSwitchManager() {
        return mSwitchManager;
    }

    @Override
    public boolean onPreferenceStartFragment(@NonNull PreferenceFragmentCompat caller, @NonNull Preference pref) {
        if (caller instanceof SettingsFragment || caller instanceof AboutSettingsFragment) {
            onStartSubSettingsForArguments(this, pref, false);
            return true;
        }
        return false;
    }

    public class ViewPagerChangeListener extends ViewPager2.OnPageChangeCallback {
        @Override
        public void onPageSelected(int position) {
            super.onPageSelected(position);
            mSwitchManager.setSelectedPosition(position, true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        PageDecorator.onResume();
        if (mContentAdapter != null) XposedActivateHelper.init(this);
    }

    @Override
    protected void onPause() {
        XposedActivateHelper.clear(this);
        super.onPause();
        PageDecorator.onPause();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        if (mViewPager != null) {
            outState.putInt(STATE_CURRENT_PAGE, mViewPager.getCurrentItem());
        }
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onDestroy() {
        mStartupHandler.removeCallbacksAndMessages(null);
        mPostFirstFrameFallback = null;
        mPrewarmSettingsTask = null;
        mPrewarmAboutTask = null;
        if (mPostFirstFrameDecorTask != null && getWindow() != null) {
            getWindow().getDecorView().removeCallbacks(mPostFirstFrameDecorTask);
            mPostFirstFrameDecorTask = null;
        }
        MessageQueue queue = Looper.getMainLooper().getQueue();
        for (MessageQueue.IdleHandler handler : mStartupIdleHandlers) {
            queue.removeIdleHandler(handler);
        }
        mStartupIdleHandlers.clear();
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
