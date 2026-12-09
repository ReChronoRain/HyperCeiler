package com.sevtinge.hyperceiler.about;

import android.graphics.Rect;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.FragmentManager;

import com.sevtinge.hyperceiler.common.utils.Os4Appearance;
import com.sevtinge.hyperceiler.R;

import fan.appcompat.app.Fragment;

public class AboutPageFragment extends Fragment {

    private boolean mContentRequested;
    private boolean mContentCommitted;
    private boolean mViewInflated;
    private boolean mTabVisible;
    private boolean mChildInsetDispatched;
    private Rect mLastContentInset;
    private Integer mLastExtraPadding;
    private AboutSettingsFragment mAboutSettingsFragment;

    private final FragmentManager.FragmentLifecycleCallbacks mChildLifecycleCallbacks =
        new FragmentManager.FragmentLifecycleCallbacks() {
            @Override
            public void onFragmentViewCreated(
                @NonNull FragmentManager fm,
                @NonNull androidx.fragment.app.Fragment f,
                @NonNull View v,
                @Nullable Bundle savedInstanceState
            ) {
                if (f instanceof AboutSettingsFragment aboutFragment) {
                    if (!mChildInsetDispatched && mLastContentInset != null) {
                        mChildInsetDispatched = true;
                        aboutFragment.onContentInsetChanged(new Rect(mLastContentInset));
                    }
                    if (mLastExtraPadding != null) {
                        aboutFragment.onExtraPaddingChanged(mLastExtraPadding);
                    }
                    ViewCompat.requestApplyInsets(v);
                }
            }
        };

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        boolean os4Appearance = Os4Appearance.isActive(requireActivity());
        if (os4Appearance) setThemeRes(R.style.Os4AboutNavigatorContentTheme);
        super.onCreate(savedInstanceState);
        if (!os4Appearance) setThemeRes(R.style.AboutNavigatorContentTheme);
        getChildFragmentManager().registerFragmentLifecycleCallbacks(mChildLifecycleCallbacks, false);
    }

    @Override
    public void onContentInsetChanged(Rect rect) {
        super.onContentInsetChanged(rect);
        if (rect != null) {
            mLastContentInset = new Rect(rect);
            if (getAboutSettingsFragment() != null) {
                mChildInsetDispatched = true;
            }
        }
    }

    @Override
    public void onExtraPaddingChanged(int extraHorizontalPadding) {
        super.onExtraPaddingChanged(extraHorizontalPadding);
        mLastExtraPadding = extraHorizontalPadding;
    }

    @Override
    public View onInflateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_about, container, false);
    }

    @Override
    public void onViewInflated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewInflated(view, savedInstanceState);
        mViewInflated = true;
        androidx.fragment.app.Fragment existing = getChildFragmentManager().findFragmentById(R.id.prefs);
        if (existing instanceof AboutSettingsFragment aboutFragment) {
            mAboutSettingsFragment = aboutFragment;
            mContentCommitted = true;
            aboutFragment.setTabVisible(mTabVisible);
            return;
        }
        if (mContentRequested || getUserVisibleHint()) {
            attachContentIfNeeded();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void setUserVisibleHint(boolean isVisibleToUser) {
        super.setUserVisibleHint(isVisibleToUser);
        setTabVisible(isVisibleToUser);
        if (isVisibleToUser) {
            ensureContentLoaded();
        }
    }

    public void setTabVisible(boolean visible) {
        mTabVisible = visible;
        AboutSettingsFragment child = getAboutSettingsFragment();
        if (child != null) {
            child.setTabVisible(visible);
        }
    }

    public void ensureContentLoaded() {
        mContentRequested = true;
        if (mViewInflated && isAdded()) {
            attachContentIfNeeded();
        }
    }

    @Nullable
    private AboutSettingsFragment getAboutSettingsFragment() {
        if (mAboutSettingsFragment != null) {
            return mAboutSettingsFragment;
        }
        if (!isAdded()) {
            return null;
        }
        androidx.fragment.app.Fragment existing = getChildFragmentManager().findFragmentById(R.id.prefs);
        if (existing instanceof AboutSettingsFragment aboutFragment) {
            mAboutSettingsFragment = aboutFragment;
            return aboutFragment;
        }
        return null;
    }

    private void attachContentIfNeeded() {
        if (!mViewInflated || !isAdded() || mContentCommitted) {
            return;
        }
        androidx.fragment.app.Fragment existing = getChildFragmentManager().findFragmentById(R.id.prefs);
        if (existing instanceof AboutSettingsFragment aboutFragment) {
            mAboutSettingsFragment = aboutFragment;
            mContentCommitted = true;
            aboutFragment.setTabVisible(mTabVisible);
            return;
        }
        mContentCommitted = true;
        mChildInsetDispatched = false;
        AboutSettingsFragment fragment = new AboutSettingsFragment();
        fragment.setTabVisible(mTabVisible);
        mAboutSettingsFragment = fragment;
        getChildFragmentManager()
            .beginTransaction()
            .replace(R.id.prefs, fragment)
            .commitAllowingStateLoss();
    }

    @Override
    public void onDestroyView() {
        mViewInflated = false;
        mContentCommitted = false;
        mChildInsetDispatched = false;
        mAboutSettingsFragment = null;
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        getChildFragmentManager().unregisterFragmentLifecycleCallbacks(mChildLifecycleCallbacks);
        super.onDestroy();
    }
}
