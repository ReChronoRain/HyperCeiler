package com.sevtinge.hyperceiler.settings;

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
import com.sevtinge.hyperceiler.ui.PageBarScrim;

import fan.appcompat.app.Fragment;

public class SettingsPageFragment extends Fragment {

    private boolean mContentRequested;
    private boolean mContentCommitted;
    private boolean mViewInflated;
    private boolean mChildInsetDispatched;
    private Rect mLastContentInset;

    private final FragmentManager.FragmentLifecycleCallbacks mChildLifecycleCallbacks =
        new FragmentManager.FragmentLifecycleCallbacks() {
            @Override
            public void onFragmentViewCreated(
                @NonNull FragmentManager fm,
                @NonNull androidx.fragment.app.Fragment f,
                @NonNull View v,
                @Nullable Bundle savedInstanceState
            ) {
                if (f instanceof SettingsFragment settingsFragment) {
                    if (!mChildInsetDispatched && mLastContentInset != null) {
                        mChildInsetDispatched = true;
                        settingsFragment.onContentInsetChanged(new Rect(mLastContentInset));
                    }
                    ViewCompat.requestApplyInsets(v);
                }
            }
        };

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        boolean os4Appearance = Os4Appearance.isActive(requireActivity());
        if (os4Appearance) setThemeRes(R.style.Os4NavigatorContentTheme);
        super.onCreate(savedInstanceState);
        if (!os4Appearance) setThemeRes(R.style.NavigatorContentTheme);
        getChildFragmentManager().registerFragmentLifecycleCallbacks(mChildLifecycleCallbacks, false);
    }

    @Override
    public void onContentInsetChanged(Rect rect) {
        super.onContentInsetChanged(rect);
        if (rect != null) {
            mLastContentInset = new Rect(rect);
            if (getChildFragmentManager().findFragmentById(R.id.prefs_container) instanceof SettingsFragment) {
                mChildInsetDispatched = true;
            }
        }
    }

    @Override
    public View onInflateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings, container, false);
    }

    @Override
    public void onViewInflated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewInflated(view, savedInstanceState);
        mViewInflated = true;
        if (getActionBar() != null) {
            getActionBar().setTitle(R.string.navigation_settings_title);
        }
        PageBarScrim.attach(view);
        if (getChildFragmentManager().findFragmentById(R.id.prefs_container) != null) {
            mContentCommitted = true;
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
        if (isVisibleToUser) {
            ensureContentLoaded();
        }
    }

    public void ensureContentLoaded() {
        mContentRequested = true;
        if (mViewInflated && isAdded()) {
            attachContentIfNeeded();
        }
    }

    private void attachContentIfNeeded() {
        if (!mViewInflated || !isAdded() || mContentCommitted) {
            return;
        }
        if (getChildFragmentManager().findFragmentById(R.id.prefs_container) != null) {
            mContentCommitted = true;
            return;
        }
        mContentCommitted = true;
        mChildInsetDispatched = false;
        getChildFragmentManager()
            .beginTransaction()
            .replace(R.id.prefs_container, new SettingsFragment())
            .commitAllowingStateLoss();
    }

    @Override
    public void onDestroyView() {
        mViewInflated = false;
        mContentCommitted = false;
        mChildInsetDispatched = false;
        super.onDestroyView();
    }

    @Override
    public void onDestroy() {
        getChildFragmentManager().unregisterFragmentLifecycleCallbacks(mChildLifecycleCallbacks);
        super.onDestroy();
    }
}
