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

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.about.AboutPageFragment;
import com.sevtinge.hyperceiler.about.AboutSettingsFragment;
import com.sevtinge.hyperceiler.common.utils.AppSettingsStore;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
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

public class HomePageActivity extends AppCompatActivity
    implements ActivityCallback,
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
    private Runnable mPostFirstFrameDecorTask;
    private MessageQueue.IdleHandler mStartupIdleHandler;
    private boolean mScrolling;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(com.sevtinge.hyperceiler.utils.LanguageHelper.wrapContext(newBase));
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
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
        mSwitchManager = new SwitchManager(findViewById(R.id.container));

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
            private int prepared = -1;

            @Override
            public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {
                if (positionOffset > 0.02f && positionOffset < 0.98f) {
                    int target = position + 1;
                    // 一次滑动中，同一目标只需准备一次，避免每帧查找子页面。
                    if (target == prepared || target >= mContentAdapter.getItemCount()) return;
                    prepared = target;
                    ensurePageContentLoaded(target);
                    if (position == 1) updateAboutTabVisibility(true);
                }
            }

            @Override
            public void onPageSelected(int position) {
                ensurePageContentLoaded(position);
                updateAboutTabVisibility(position == 2);
            }

            @Override
            public void onPageScrollStateChanged(int state) {
                mScrolling = state != ViewPagerCompat.SCROLL_STATE_IDLE;
                if (!mScrolling && mViewPager != null) {
                    prepared = -1;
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
        // 首帧仅保留相邻页外壳，滑动、选页及状态恢复仍可以立即请求内容。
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
            //settingsPage.ensureContentLoaded();
        } else if (fragment instanceof AboutPageFragment aboutPage) {
            //aboutPage.ensureContentLoaded();
        }
    }

    private void updateAboutTabVisibility(boolean visible) {
        Fragment fragment = getPageFragment(2);
        if (fragment instanceof AboutPageFragment aboutPage) {
            //aboutPage.setTabVisible(visible);
        }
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
        // 仅用户打开首页后导入日志，后台读取配置时不执行。
        LogManager.init(this, null, () -> XposedLogLoader.syncLogsToDatabaseSync(this));
        AppInitializer.initOnActivityPostFirstFrame(this);
        schedulePageWarmup(1);
    }

    // 完全推迟到首次切页会阻塞动画。空闲时一次只准备一页，滑动、离开或后台不抢占主线程。
    private void schedulePageWarmup(int page) {
        mStartupHandler.postDelayed(() -> {
            if (!canWarmUp()) return;
            mStartupIdleHandler = () -> {
                mStartupIdleHandler = null;
                if (canWarmUp()) {
                    ensurePageContentLoaded(page);
                    if (page == 1) schedulePageWarmup(2);
                }
                return false;
            };
            Looper.getMainLooper().getQueue().addIdleHandler(mStartupIdleHandler);
        }, 250L);
    }

    private boolean canWarmUp() {
        return !isFinishing() && !isDestroyed() && hasWindowFocus() && !mScrolling
            && mViewPager != null && mViewPager.getCurrentItem() == 0;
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
        if (mPostFirstFrameDecorTask != null && getWindow() != null) {
            getWindow().getDecorView().removeCallbacks(mPostFirstFrameDecorTask);
            mPostFirstFrameDecorTask = null;
        }
        removeStartupIdleHandler();
        XposedActivateHelper.clear(this);
        super.onDestroy();
    }

    private void removeStartupIdleHandler() {
        if (mStartupIdleHandler == null) return;
        Looper.getMainLooper().getQueue().removeIdleHandler(mStartupIdleHandler);
        mStartupIdleHandler = null;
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
