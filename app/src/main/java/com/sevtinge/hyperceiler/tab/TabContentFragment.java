package com.sevtinge.hyperceiler.tab;

import android.graphics.Color;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.viewpager.widget.ViewPagerCompat;

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.about.AboutPageFragment;
import com.sevtinge.hyperceiler.home.HomePageFragment;
import com.sevtinge.hyperceiler.home.order.OnCompleteCallBack;
import com.sevtinge.hyperceiler.home.utils.IntentUtils;
import com.sevtinge.hyperceiler.settings.SettingsPageFragment;
import com.sevtinge.hyperceiler.utils.DialogHelper;

import fan.appcompat.app.ActionBar;
import fan.core.utils.HyperMaterialUtils;
import fan.navigator.Navigator;
import fan.navigator.NavigatorFragmentListener;
import fan.os.Build;

public class TabContentFragment extends BaseFragment implements NavigatorFragmentListener {

    public static final String NAVIGATOR_FRAGMENT_ID_KEY = "NAVIGATOR_FRAGMENT_ID_KEY";

    private int mCurrentIndex = 0;

    private MenuItem mQuickRestartMenu;
    private MenuItem mFunctionSettingMenu;

    private ActionBar mActionBar;
    private DraggableViewPager mViewPager;
    private DynamicFragmentPagerAdapter mAdapter;


    private Fragment mCurrentFragment;
    private final TabActionBarStateMemo mActionBarStateMemo = new TabActionBarStateMemo();

    @Override
    public int getThemeRes() {
        return R.style.TabContentFragmentTheme;
    }

    @Override
    public int getLayoutRes() {
        return R.layout.fragment_content;
    }

    @Override
    public void initView(@NonNull View view) {
        mActionBar = getActionBar();
        mViewPager = view.findViewById(R.id.vp_fragments);

        setupViewPager();

        Navigator navigator = Navigator.get(this);
        if (navigator != null && mActionBar != null) {
            navigator.setActionBar(mActionBar);
        }
        if (navigator != null) {
            /*navigator.setTopLabelReselectListener(new TopNavigation.OnLabelReselectedListener() {
                @Override
                public boolean onLabelReselected(Navigator.Label label, NavigatorInfo navigatorInfo) {
                    return true;
                }
            });*/
            navigator.setNavigatorSwitchIcon(R.drawable.ic_panel_tab_switch);
            navigator.setNavigatorNSwitchIcon(R.drawable.ic_panel_sidebar_switch);
            if (navigator.getBottomTabView() != null) {
                navigator.getBottomTabView().setAdvancedMaterialEnabled(true);
                navigator.getBottomTabView().setGradientBackground(true);
            }
        }
    }

    @Override
    protected void applySearchMaskAndFloat(boolean contentNotCovered) {
        if (HyperMaterialUtils.isFeatureEnable(getContext())) {
            getActionBar().setMaskColor(Color.TRANSPARENT);
        }
    }

    @Override
    public void onUpdateArguments(@Nullable Bundle args) {
        super.onUpdateArguments(args);
        if (mViewPager != null && mAdapter != null) {
            int index = args.getInt(NAVIGATOR_FRAGMENT_ID_KEY, mViewPager.getCurrentItem());
            int indexForRTL = mAdapter.toIndexForRTL(index);
            mViewPager.setCurrentItem(indexForRTL, mViewPager.isDraggable());
        }
    }

    private void setupViewPager() {
        if (mActionBar != null) {
            mActionBar.recheckOverlayMaskState(false);
        }

        mAdapter = new DynamicFragmentPagerAdapter(this);
        mAdapter.addFragment(new HomePageFragment());
        mAdapter.addFragment(new SettingsPageFragment());
        mAdapter.addFragment(new AboutPageFragment());

        mViewPager.setAdapter(mAdapter);

        mViewPager.addOnPageChangeListener(new ViewPagerCompat.OnPageChangeListener() {
            @Override
            public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {

            }

            @Override
            public void onPageSelected(int position) {
                handlePageSelected(position);
            }

            @Override
            public void onPageScrollStateChanged(int state) {

            }
        });

        mCurrentIndex = mAdapter.toIndexForRTL(mCurrentIndex);
        mViewPager.setCurrentItem(mCurrentIndex);
        mViewPager.setDraggable(!Build.IS_TABLET);

        mCurrentFragment = mAdapter.getFragment(mCurrentIndex, true);
        invalidateOptionsMenu();

        mActionBarStateMemo.onTabChanged(mActionBar, mViewPager.getCurrentItem());
    }

    private void handlePageSelected(int position) {
        mCurrentIndex = position;
        mCurrentFragment = mAdapter.getFragment(position, true);
        if (mCurrentFragment != null) {
            mCurrentFragment.setUserVisibleHint(true);
        }

        int indexForRTL = mAdapter.toIndexForRTL(position);
        if (Navigator.get(this) != null) {
            Navigator.get(this).selectTab(indexForRTL);
            Navigator.get(this).selectTopNavigationLabel(indexForRTL);
        }
        setupActionBar(position);
    }

    private void setupActionBar(int position) {
        if (mActionBar != null) {
            if (position == 0) {
                mActionBar.setTitle(com.sevtinge.hyperceiler.core.R.string.app_name);
                if (mQuickRestartMenu != null) mQuickRestartMenu.setVisible(true);
                if (mFunctionSettingMenu != null) mFunctionSettingMenu.setVisible(true);
            } else if (position == 1) {
                mActionBar.setTitle(R.string.navigation_settings_title);
                if (mQuickRestartMenu != null) mQuickRestartMenu.setVisible(false);
                if (mFunctionSettingMenu != null) mFunctionSettingMenu.setVisible(false);
            } else if (position == 2) {
                mActionBar.setTitle(R.string.navigation_about_title);
                if (mQuickRestartMenu != null) mQuickRestartMenu.setVisible(false);
                if (mFunctionSettingMenu != null) mFunctionSettingMenu.setVisible(false);
            }
            mActionBarStateMemo.onTabChanged(mActionBar, position);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (mViewPager != null) {
            getMenuInflater().inflate(R.menu.home_menu, menu);
        }

        mQuickRestartMenu = menu.findItem(R.id.quick_restart);
        mFunctionSettingMenu = menu.findItem(R.id.function_setting);

        if (mCurrentIndex != 0) {
            mQuickRestartMenu.setVisible(false);
            mFunctionSettingMenu.setVisible(false);
        }

        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int itemId = item.getItemId();
        if (itemId == R.id.function_setting) {
            if (mViewPager != null) {
                Fragment fragment = mAdapter.getFragment(mCurrentIndex, true);
                if (fragment instanceof HomePageFragment) {
                    IntentUtils.goToCustomOrderDialog(requireActivity(), (OnCompleteCallBack) fragment);
                }
            }
        } else if (itemId == R.id.quick_restart) {
            DialogHelper.showRestartDialog(requireContext());
        }
        return super.onOptionsItemSelected(item);
    }


    public void setSearchActionMode(boolean enter) {
        if (enter) {
            mViewPager.setDraggable(false);
            hideBottomTabView();
        } else {
            mViewPager.setDraggable(true);
            showBottomTabView();
        }
    }

    private void showBottomTabView() {
        Navigator navigator = Navigator.get(this);
        if (navigator != null) {
            if (navigator.getBottomTabView() != null) {
                navigator.getBottomTabView().show(true);
            }
        }
    }

    private void hideBottomTabView() {
        Navigator navigator = Navigator.get(this);
        if (navigator != null) {
            if (navigator.getBottomTabView() != null) {
                navigator.getBottomTabView().hide(true);
            }
        }
    }
}
