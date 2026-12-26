package com.sevtinge.hyperceiler.tab;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;

import fan.appcompat.app.Fragment;

public abstract class PagerFragment extends BaseFragment {

    public static final String TAG = "PagerFragment";
    public static final String BUNDLE_KEY_PAGE_TITLE = "bundle_key_page_title";
    public static final String BUNDLE_KEY_PAGE_NAVIGATOR_ID = "bundle_key_page_navigator_id";
    public static final String BUNDLE_KEY_PAGE_IS_NAVIGATOR = "bundle_key_page_is_navigator";

    protected String mPageTitle;
    protected int mPageNavigatorId;
    protected boolean mPageIsNavigator;


    protected Fragment mCurrentFragment;
    private BaseFragment mCurrentTopFragment;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (getArguments() != null) {
            Bundle args = getArguments();
            mPageTitle = args.getString(BUNDLE_KEY_PAGE_TITLE, "");
            mPageNavigatorId = args.getInt(BUNDLE_KEY_PAGE_NAVIGATOR_ID, -1);
            mPageIsNavigator = args.getBoolean(BUNDLE_KEY_PAGE_IS_NAVIGATOR, false);
            getBundleData(args);
            //setThemeRes(0x7f12012e);
        }
    }

    public void getBundleData(Bundle args) {

    }

    public String getPageTitle() {
        return mPageTitle;
    }

    public String getPageName() {
        return getClass().getSimpleName();
    }

    public BaseFragment getTopFragment() {
        if (mCurrentFragment != null && mCurrentFragment.isAdded()) {
            FragmentManager childFragmentManager = mCurrentFragment.getChildFragmentManager();
            if (childFragmentManager.getBackStackEntryCount() > 0) {
                BaseFragment fragment = (BaseFragment) childFragmentManager.findFragmentByTag("miuix.content.child");
                if (fragment instanceof Fragment) {
                    return fragment;
                }
            }
            return (BaseFragment) mCurrentFragment;
        }
        return null;
    }
}
