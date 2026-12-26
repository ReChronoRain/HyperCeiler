package com.sevtinge.hyperceiler.tab;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.sevtinge.hyperceiler.R;

import fan.appcompat.app.ActionBarTransitionListener;
import fan.appcompat.app.Fragment;
import fan.navigator.Navigator;
import fan.nestedheader.widget.NestedHeaderLayout;

public abstract class BaseFragment extends Fragment implements Navigator.NavigatorStateListener {

    protected View mRootView;

    protected ActionBarTransitionListener mActionBarTransitionListener = new ActionBarTransitionListener() {

        @Override
        public void onActionBarResizing(int toState, float collapseRatio, int heightGap) {}

        @Override
        public void onExpandStateChanged(int newState) {}

        @Override
        public void onOverlayMaskStateChanged(boolean contentNotCovered) {
            applySearchMaskAndFloat(!contentNotCovered);
        }
    };

    public int getThemeRes() {
        return 0;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int themeRes = getThemeRes();
        if (themeRes != 0) setThemeRes(themeRes);
        initActionBar();
    }

    protected void initActionBar() {
        if (getActionBar() != null) {
            getActionBar().addActionBarTransitionListener(mActionBarTransitionListener);
        }
    }

    protected void applySearchMaskAndFloat(boolean contentNotCovered) {

    }


    public abstract int getLayoutRes();
    public abstract void initView(@NonNull View view);

    public View getScrollView() {
        return null;
    }

    @Nullable
    @Override
    public View onInflateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        mRootView = inflater.inflate(getLayoutRes(), container, false);
        initView(mRootView);
        return mRootView;
    }

    @Override
    public void onViewInflated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewInflated(view, savedInstanceState);

        View scrollView = getScrollView();
        if (scrollView != null) {
            registerCoordinateScrollView(scrollView);
        }
        setCorrectNestedScrollMotionEventEnabled(true);
        Navigator navigator = Navigator.get(this);
        if (navigator != null) {
            navigator.addNavigatorStateListener(this);
        }
        if (scrollView instanceof NestedHeaderLayout nestedHeaderLayout) {
            nestedHeaderLayout.setEnableBlur(false);
            nestedHeaderLayout.setScrollableViewClipEnabled(false);
        }
    }

    @Override
    public void onDestroyView() {
        View scrollView = getScrollView();
        if (scrollView != null) {
            unregisterCoordinateScrollView(scrollView);
        }
        super.onDestroyView();
        Navigator navigator = Navigator.get(this);
        if (navigator != null) {
            navigator.removeNavigatorStateListener(this);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        int menuRes = getMenuRes();
        if (menuRes != 0) {
            getMenuInflater().inflate(menuRes, menu);
        }
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int itemId = item.getItemId();
        onMenuItemSelected(itemId);
        return super.onOptionsItemSelected(item);
    }

    public int getMenuRes() {
        return 0;
    }

    public void onMenuItemSelected(int itemId) {

    }
}
