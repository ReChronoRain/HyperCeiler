package com.sevtinge.hyperceiler.about;

import static com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px;
import static com.sevtinge.hyperceiler.provision.utils.NetworkManager.isInternetAvailable;
import static com.sevtinge.hyperceiler.provision.utils.NetworkManager.isNetworkConnected;
import static com.sevtinge.hyperceiler.utils.GithubUserContentGetter.getUserAvatar;
import static com.sevtinge.hyperceiler.utils.GithubUserContentGetter.getUserName;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;
import androidx.preference.Preference;
import androidx.recyclerview.widget.RecyclerView;

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.about.controller.BgEffectController;
import com.sevtinge.hyperceiler.about.widget.DeviceInfoCard;
import com.sevtinge.hyperceiler.about.widget.DeviceNameCard;
import com.sevtinge.hyperceiler.about.widget.VersionCard;
import com.sevtinge.hyperceiler.about.widget.VersionNameCard;
import com.sevtinge.hyperceiler.common.base.BasePreferenceFragment;
import com.sevtinge.hyperceiler.common.log.AndroidLog;
import com.sevtinge.hyperceiler.home.widget.SwitchManager;
import com.sevtinge.hyperceiler.home.widget.SwitchView;
import com.sevtinge.hyperceiler.ui.HomePageActivity;
import com.sevtinge.hyperceiler.utils.ActionBarUtils;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import fan.animation.Folme;
import fan.appcompat.app.ActionBar;
import fan.device.DeviceUtils;
import fan.internal.utils.ViewUtils;
import fan.os.Build;
import fan.preference.PreferenceFragment;
import fan.springback.view.SpringBackLayout;

public class AboutSettingsFragment extends BasePreferenceFragment
    implements View.OnScrollChangeListener {

    VersionCard mVersionCardView;
    DeviceNameCard mDeviceNameCardView;
    VersionNameCard mVersionNameCardView;
    DeviceInfoCard mDeviceInfoCardView;

    private int scrollValue = 0;

    private boolean isFirst = true;
    private boolean isReboot = false;
    private final boolean isRunning = false;

    private FrameLayout mContentView;

    private View mRootView;

    private View mBgEffectView;
    private BgEffectController mBgEffectController;

    private View mVersionCardClickView;

    private View mGridViewRoot;
    private SpringBackLayout SpringBack;
    private NestedScrollView scrollView;
    private View scrollLayout;

    private TextView noteLyout;

    private ViewUtils.RelativePadding mViewInitPadding;

    private Preference mAuthor;


    private final List<View> mCards = new ArrayList<>();
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    private volatile ExecutorService executor = Executors.newSingleThreadExecutor();
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private long lastNetworkCheck = 0;

    private boolean userInfoUpdated = false;
    private boolean mTabVisible = false;
    private boolean mNetworkInitialized = false;

    @NonNull
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        if (executor.isShutdown()) {
            executor = Executors.newSingleThreadExecutor();
        }
        if (container != null) {
            updateFragmentView(container);
        }
        if (mRootView == null) {
            mRootView = inflater.inflate(R.layout.about_settings, container, false);

            ViewGroup prefsContainer = mRootView.findViewById(R.id.prefs_container);
            View onCreateView = super.onCreateView(inflater, container, savedInstanceState);
            setOverlayMode();
            prefsContainer.addView(onCreateView);

            setRecyclerViewPadding();

            mGridViewRoot = mRootView.findViewById(R.id.device_params);
            mGridViewRoot.setVisibility(View.GONE);

            scrollLayout = mRootView.findViewById(R.id.scroll_layout);

            mVersionCardClickView = mRootView.findViewById(R.id.version_card_click_view);

            mVersionCardView = mRootView.findViewById(R.id.version_card_view);

            //mDeviceNameCardView = mRootView.findViewById(R.id.device_name_card_view);
            //mVersionNameCardView = mRootView.findViewById(R.id.version_name_card_view);
            mDeviceInfoCardView = mRootView.findViewById(R.id.device_info_card_view);
            if (mDeviceInfoCardView != null) mCards.add(mDeviceInfoCardView);

            //noteLyout = view.findViewById(R.id.disclaimer);
            scrollView = mRootView.findViewById(R.id.scrollview);
            SpringBack = mRootView.findViewById(R.id.springview);

            registerCoordinateScrollView(mRootView);

            scrollView.setOnScrollChangeListener(this);
            SpringBack.setOnScrollChangeListener(this);

            setShaderBackGround();
        }
        return mRootView;
    }

    @Override
    public void onCreatePreferences(@Nullable Bundle savedInstanceState, @Nullable String rootKey) {
        setPreferencesFromResource(R.xml.prefs_about, rootKey);

        mAuthor = findPreference("prefs_key_about_author");

        if (mAuthor == null) {
            AndroidLog.e("AboutSettingsFragment", "mAuthor is null! Check XML key.");
            return;
        }

        if (mTabVisible) {
            initNetworkIfNeeded();
        }
    }

    private void initNetworkIfNeeded() {
        if (mNetworkInitialized || mAuthor == null) {
            return;
        }
        mNetworkInitialized = true;
        checkNetwork();
        registerNetworkCallback();
    }

    public void setTabVisible(boolean visible) {
        if (mTabVisible == visible) {
            return;
        }
        mTabVisible = visible;
        if (visible) {
            initNetworkIfNeeded();
            startRuntimeShader();
        } else {
            pauseRuntimeShader();
        }
    }

    private void loadInfoFromNetwork() {
        if (userInfoUpdated) return;
        userInfoUpdated = true;
        new Thread(() -> {
            try {
                Bitmap bitmap = getUserAvatar("89193494", "256");
                String name = getUserName("Sevtinge");

                runOnUiThreadIfAlive(() -> {
                    if (mAuthor != null) {
                        mAuthor.setIcon(new BitmapDrawable(getResources(), bitmap));
                        mAuthor.setTitle(name != null ? name : "Sevtinge");
                    }
                });
            } catch (Exception e) {
                e.printStackTrace();
            }
        }).start();
    }


    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        RecyclerView recyclerView = getListView();
        if (recyclerView != null) {
            recyclerView.setFocusableInTouchMode(false);
        }

        if (getActivity() instanceof HomePageActivity activity) {
            SwitchManager switchManager = activity.getSwitchManager();
            if (switchManager == null) {
                return;
            }
            SwitchView switchView = switchManager.getSwitchView();
            postIfViewAlive(switchView, () -> {
                if (mVersionCardClickView == null || mDeviceInfoCardView == null) {
                    return;
                }
                int[] switchLocation = new int[2];
                int[] versionCardClickLocation = new int[2];

                switchView.getLocationOnScreen(switchLocation);
                int switchTop = switchLocation[1];
                //Toast.makeText(requireContext(), "1 " + switchTop, Toast.LENGTH_SHORT).show();

                mVersionCardClickView.getLocationOnScreen(versionCardClickLocation);
                int versionCardClickTop = versionCardClickLocation[1];
                //Toast.makeText(requireContext(), "2 " + versionCardClickTop, Toast.LENGTH_SHORT).show();

                int h1 = switchTop - versionCardClickTop;

                postIfViewAlive(mDeviceInfoCardView, () -> {
                    Context context = getSafeContext();
                    if (context == null) {
                        return;
                    }
                    int deviceHeight = mDeviceInfoCardView.getHeight();

                    int nav = context.getResources().getDimensionPixelSize(fan.theme.R.dimen.miuix_theme_content_padding_end);

                    int h = h1 - nav - deviceHeight;

                    if (switchManager.isFloatingStyle()) {
                        h += dp2px(4);
                    }

                    if (h >= 700) {
                        ViewGroup.LayoutParams params = mVersionCardClickView.getLayoutParams();
                        params.height = h;
                        mVersionCardClickView.setLayoutParams(params);
                    }
                });
            });
        }

    }

    @Override
    public void onStart() {
        super.onStart();
        // 从子设置直接打开时没有首页的标题栏。卡片仍需刷新版本和点击说明。
        ActionBar actionBar = getAppCompatActionBar();
        View barView = actionBar == null ? null : actionBar.getActionBarView();
        View title = actionBar == null ? null : actionBar.getTitleView(0);
        initCardView(title, barView);
        if (actionBar != null) {
            actionBar.setTitle(R.string.navigation_about_title);
            var expanded = actionBar.getExpandTitle();
            if (expanded != null) expanded.setTitle("");
            actionBar.setExpandState(0);
            actionBar.setResizable(false);
            if (barView != null) barView.requestFocus();

            if (isFirst && mVersionCardView != null && title != null) {
                isFirst = false;
                mVersionCardView.getAboutAnimationController().setActionBarAlpha(title);
            }
        }
        if (mHandler != null && !isReboot) {
            if (mTabVisible) {
                startRuntimeShader();
            } else {
                prepareRuntimeShaderStaticFrame();
            }
        }
        isReboot = false;
        //setShadowEffect();
    }

    @Override
    public void onStop() {
        stopRuntimeShader();
        super.onStop();
    }

    @Override
    public void onResume() {
        super.onResume();

        //adjustBackgroundForOverlay();
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        setActionBar();
        if (mBgEffectController != null) {
            mBgEffectController.stop();
        }
        if (mTabVisible) {
            startRuntimeShader();
        } else {
            prepareRuntimeShaderStaticFrame();
        }
        setRecyclerViewPadding();
    }

    @Override
    public void onContentInsetChanged(Rect rect) {
        super.onContentInsetChanged(rect);
        if (mRootView != null) {
            ViewUtils.RelativePadding relativePadding = new ViewUtils.RelativePadding(mViewInitPadding);
            boolean isLayoutRtl = ViewUtils.isLayoutRtl(mRootView);
            relativePadding.start += isLayoutRtl ? rect.right : rect.left;
            relativePadding.end += isLayoutRtl ? rect.left : rect.right;
            relativePadding.bottom = rect.top;
            relativePadding.applyToView(mRootView);
            setRecyclerViewPadding();
        }
    }

    @Override
    public void onExtraPaddingChanged(int extra) {
        super.onExtraPaddingChanged(extra);
        if (mDeviceInfoCardView != null && Build.IS_TABLET) {
            mDeviceInfoCardView.setPaddingRelative(extra, mDeviceInfoCardView.getPaddingTop(), extra, mDeviceInfoCardView.getPaddingBottom());
        }
    }

    public ActionBar getAppCompatActionBar() {
        Fragment parent = getParentFragment();
        if (parent instanceof fan.appcompat.app.Fragment fragment) {
            return fragment.getActionBar();
        } else {
            return null;
        }
    }

    public static void updateFragmentView(View view) {
        ViewGroup actionBarOverlayLayout = ActionBarUtils.getActionBarOverlayLayout(view);
        if (!Build.IS_TABLET && actionBarOverlayLayout != null) {
            actionBarOverlayLayout.setBackgroundResource(android.R.color.transparent);
        }
    }

    private void setOverlayMode() {
        try {
            Field declaredField = PreferenceFragment.class.getDeclaredField("mIsOverlayMode");
            declaredField.setAccessible(true);
            declaredField.set(this, Boolean.FALSE);
        } catch (Exception e) {
            AndroidLog.e("AboutSettingsFragment", "setOverlayMode failed", e);
        }
    }

    private void setActionBar() {
        ActionBar actionBar = getAppCompatActionBar();
        if (actionBar != null) {
            postIfViewAlive(actionBar.getActionBarView(), () -> {
                var expanded = actionBar.getExpandTitle();
                if (expanded != null) expanded.setTitle("");
                actionBar.setExpandState(0);
                actionBar.setResizable(false);
            });
        }
    }

    public void setRecyclerViewPadding() {
        RecyclerView recyclerView = getListView();
        if (recyclerView != null) {
            View view = (View) recyclerView.getParent();
            if (view instanceof SpringBackLayout) {
                view.setEnabled(false);
                postIfViewAlive(recyclerView, () -> setListViewPadding(recyclerView));
            }
        }
    }

    private void setListViewPadding(RecyclerView recyclerView) {
        if (mGridViewRoot != null && mGridViewRoot.getVisibility() == View.GONE) {
            recyclerView.setPaddingRelative(
                recyclerView.getPaddingStart(),
                (int) (recyclerView.getPaddingTop() * 1.3f),
                recyclerView.getPaddingEnd(),
                (recyclerView.getPaddingBottom() / 3) + recyclerView.getResources().getDimensionPixelOffset(R.dimen.switch_view_height) + recyclerView.getResources().getDimensionPixelOffset(R.dimen.switch_view_margin_bottom)
            );
        } else {
            recyclerView.setPaddingRelative(recyclerView.getPaddingStart(), 0, recyclerView.getPaddingEnd(), 0);
        }
    }

    private void setShadowEffect() {
        float cardRadius = (float) getResources().getDimensionPixelSize(R.dimen.app_device_card_background_radius);
        for (int i = 0; i < mCards.size(); i++) {
            View view = mCards.get(i);
            if (i == 0) {
                applyShadowEffect(view, cardRadius, cardRadius, 0.0f, 0.0f);
            } if (i == mCards.size() - 1) {
                applyShadowEffect(view, 0.0f, 0.0f, cardRadius, cardRadius);
            } else {
                applyShadowEffect(view, 0.0f, 0.0f, 0.0f, 0.0f);
            }
        }
    }

    private void applyShadowEffect(View view, float leftTopRadius, float rightTopRadius, float leftBottomRadius, float rightBottomRadius) {
        Folme.useAt(view)
            .touch()
            .setTintMode(3)
            .setScale(1.0f)
            .setTouchRadius(leftTopRadius, rightTopRadius, leftBottomRadius, rightBottomRadius)
            .handleTouchOf(view);
    }

    private void initCardView(@Nullable View title, @Nullable View barView) {
        if (mVersionCardView == null) return;
        mVersionCardView.refreshUpdateStatus(title, mBgEffectView);
        mVersionCardView.refreshVersionName();
        if (mVersionCardClickView != null) {
            mVersionCardView.setCardClickView(mVersionCardClickView, barView);
        }
    }

    @Override
    public void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
        if (mVersionCardView == null) return;
        int offset;
        if (v.getId() == R.id.scrollview) {
            scrollValue = scrollY;
            offset = scrollY;
        } else if (v.getId() == R.id.springview && scrollY >= 0) {
            offset = scrollValue + scrollY;
        } else {
            return;
        }
        mVersionCardView.stopLogoAnimation();
        mVersionCardView.setScrollValue(offset);
        // 动画控制器会同时写入标题和背景，只有两者就绪后才执行。
        if (mBgEffectView == null) return;
        ActionBar actionBar = getAppCompatActionBar();
        View title = actionBar == null ? null : actionBar.getTitleView(0);
        if (title != null) mVersionCardView.setAnimation(offset, title, mBgEffectView);
    }

    private void setShaderBackGround() {
        Context context = getSafeContext();
        if (context == null) {
            return;
        }
        mViewInitPadding = new ViewUtils.RelativePadding(
            ViewCompat.getPaddingStart(mRootView),
            mRootView.getPaddingTop(),
            ViewCompat.getPaddingEnd(mRootView),
            mRootView.getPaddingBottom()
        );
        setContentViewPadding();
        if (mBgEffectView == null && mContentView != null) {
            mBgEffectView = LayoutInflater.from(context).inflate(R.layout.app_about_bg, mContentView, false);
            mContentView.addView(mBgEffectView, 0);
            mBgEffectView = mContentView.findViewById(R.id.bgEffectView);
            mBgEffectController = new BgEffectController(mBgEffectView);
        }
        if (mTabVisible) {
            startRuntimeShader();
        } else {
            prepareRuntimeShaderStaticFrame();
        }
    }

    private void setContentViewPadding() {
        Fragment parent = getParentFragment();
        if (mContentView == null && parent != null) {
            View parentRootView = parent.getView();
            if (parentRootView != null) {
                mContentView = parentRootView.findViewById(R.id.content);
                if (mContentView == null) return;
                mContentView.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                    @NonNull
                    @Override
                    public WindowInsets onApplyWindowInsets(@NonNull View v, @NonNull WindowInsets insets) {
                        v.setPadding(0, 0, 0, 0);
                        return insets;
                    }
                });
            }
        }
    }

    private void prepareRuntimeShaderStaticFrame() {
        if (mBgEffectView == null || mBgEffectController == null || DeviceUtils.isMiuiLiteRom()) {
            return;
        }
        Context context = getSafeContext();
        ActionBar actionBar = getAppCompatActionBar();
        if (context == null || actionBar == null) {
            return;
        }
        mBgEffectController.prepareStaticFrame(context.getApplicationContext(), mBgEffectView, actionBar);
    }

    private void startRuntimeShader() {
        if (mBgEffectView != null && mTabVisible) {
            if (!DeviceUtils.isMiuiLiteRom()) {
                Context context = getSafeContext();
                ActionBar actionBar = getAppCompatActionBar();
                if (context != null && actionBar != null && mBgEffectController != null
                    && mBgEffectView.getWidth() > 0 && mBgEffectView.getHeight() > 0) {
                    if (!mBgEffectController.isTypeConfigured()) {
                        mBgEffectController.prepareStaticFrame(context.getApplicationContext(), mBgEffectView, actionBar);
                    }
                    mBgEffectController.start();
                    return;
                }
                postIfViewAlive(mBgEffectView, () -> {
                    if (!mTabVisible) {
                        return;
                    }
                    Context safeCtx = getSafeContext();
                    ActionBar ab = getAppCompatActionBar();
                    if (safeCtx == null || ab == null || mBgEffectController == null) {
                        return;
                    }
                    if (!mBgEffectController.isTypeConfigured()) {
                        mBgEffectController.prepareStaticFrame(safeCtx.getApplicationContext(), mBgEffectView, ab);
                    }
                    mBgEffectController.start();
                });
            }
        }
    }

    private void pauseRuntimeShader() {
        if (mBgEffectController != null) {
            mBgEffectController.pause();
        }
    }

    private void stopRuntimeShader() {
        if (mBgEffectController != null) {
            mBgEffectController.stop();
        }
    }

    private void checkNetwork() {
        Context context = getSafeContext();
        ExecutorService worker = executor;
        if (context == null || worker.isShutdown()) {
            return;
        }
        Context appContext = context.getApplicationContext();
        try {
            worker.execute(() -> {
                boolean connected = isNetworkConnected(appContext);
                boolean internet = connected && isInternetAvailable();

                if (connected && internet) {
                    runOnUiThreadIfAlive(this::loadInfoFromNetwork);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // The view may have been destroyed while a network callback was arriving.
        }
    }

    private void updateNetworkState(boolean state) {
        if (state) {
            runOnUiThreadIfAlive(this::loadInfoFromNetwork);
        }
    }


    private void registerNetworkCallback() {
        Context context = getSafeContext();
        if (context == null) {
            return;
        }
        connectivityManager = (ConnectivityManager)
            context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);

        if (connectivityManager == null) return;

        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                checkNetworkDebounced();
            }

            @Override
            public void onLost(@NonNull Network network) {
                updateNetworkState(false);
            }

            @Override
            public void onCapabilitiesChanged(@NonNull Network network, @NonNull NetworkCapabilities caps) {
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    updateNetworkState(false);
                } else {
                    checkNetworkDebounced();
                }
            }
        };

        NetworkRequest request = new NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build();

        connectivityManager.registerNetworkCallback(request, networkCallback);
    }

    private void unregisterNetworkCallback() {
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) {}
        }
        networkCallback = null;
        connectivityManager = null;
    }

    private void checkNetworkDebounced() {
        long now = System.currentTimeMillis();
        if (now - lastNetworkCheck < 1500) return;
        lastNetworkCheck = now;
        checkNetwork();
    }

    @Override
    public void onDestroyView() {
        mNetworkInitialized = false;
        userInfoUpdated = false;
        lastNetworkCheck = 0;
        mCards.clear();
        stopRuntimeShader();
        super.onDestroyView();
        mHandler.removeCallbacksAndMessages(null);
        if (mRootView != null) {
            unregisterCoordinateScrollView(mRootView);
        }
        if (mBgEffectView != null) {
            ViewParent parent = mBgEffectView.getParent();
            if (parent instanceof ViewGroup viewGroup) {
                viewGroup.removeView(mBgEffectView);
            }
        }
        mBgEffectView = null;
        mBgEffectController = null;
        mContentView = null;
        mRootView = null;
        unregisterNetworkCallback();
        executor.shutdownNow();
    }

    @Override
    public int getPreferenceScreenResId() {
        return R.xml.prefs_about;
    }
}
