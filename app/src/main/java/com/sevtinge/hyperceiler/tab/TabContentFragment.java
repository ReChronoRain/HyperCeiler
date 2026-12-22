package com.sevtinge.hyperceiler.tab;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.viewpager.widget.ViewPagerCompat;

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.home.order.OnCompleteCallBack;
import com.sevtinge.hyperceiler.home.utils.IntentUtils;
import com.sevtinge.hyperceiler.utils.DialogHelper;

import fan.appcompat.app.ActionBar;
import fan.appcompat.app.Fragment;
import fan.appcompat.internal.app.widget.ActionBarContainer;
import fan.appcompat.internal.app.widget.ActionBarImpl;
import fan.navigator.Navigator;
import fan.navigator.NavigatorFragmentListener;
import fan.navigator.navigatorinfo.UpdateFragmentNavInfo;

public class TabContentFragment extends Fragment implements NavigatorFragmentListener {

    public static final String ARG_PAGE = "page";

    public String mCurrTab = TabViewModel.TAB_HOME;

    private MenuItem mQuickRestartMenu;
    private MenuItem mFunctionSettingMenu;

    private ActionBar mActionBar;
    private DraggableViewPager mViewPager;
    private DynamicFragmentPagerAdapter mViewPagerAdapter;

    private final TabActionBarStateMemo mActionBarStateMemo = new TabActionBarStateMemo();

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setThemeRes(R.style.TabContentFragmentTheme);
    }

    @Nullable
    @Override
    public View onInflateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_content, container, false);
    }

    @Override
    public void onViewInflated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewInflated(view, savedInstanceState);
        mViewPager = view.findViewById(R.id.vp_fragments);
        setupViewPager();
    }

    @Override
    public void onUpdateArguments(@Nullable Bundle args) {
        super.onUpdateArguments(args);
        if (mViewPager != null) {
            int i = args.getInt(ARG_PAGE, mViewPager.getCurrentItem());
            mViewPager.setCurrentItem(i, true);
        }
    }

    private void setupViewPager() {
        mActionBar = getActionBar();
        if (mActionBar != null) {
            mActionBar.recheckOverlayMaskState(false);

            if (mActionBar instanceof ActionBarImpl actionBar) {
                ActionBarContainer actionBarContainer = actionBar.getActionBarContainer();
                if (actionBarContainer != null) {
                    actionBarContainer.setClickable(false);
                }
            }
        }

        Navigator navigator = Navigator.get(this);
        if (navigator != null) {
            navigator.showTopNavigation();
            if (navigator.getBottomTabView() != null) {
                navigator.getBottomTabView().setAdvancedMaterialEnabled(true);
                navigator.getBottomTabView().setGradientBackground(true);
            }
        }

        invalidateOptionsMenu();

        mViewPagerAdapter = new DynamicFragmentPagerAdapter(this, mCurrTab);
        mViewPager.setOffscreenPageLimit(2);
        mViewPager.setAdapter(mViewPagerAdapter);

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

        if (getArguments() != null && getArguments().containsKey(ARG_PAGE)) {
            int position = getArguments().getInt(ARG_PAGE, 0);
            mViewPager.setCurrentItem(position);
        }
    }

    private void handlePageSelected(int position) {
        mCurrTab = TabViewModel.getTabAt(position);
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
        selectNavigationItem(position);
        setupActionBar(position);
        invalidateOptionsMenu();
    }

    private void selectNavigationItem(int index) {
        switch (index) {
            case 0 -> navigateToHome();
            case 1 -> navigateToSettings();
            case 2 -> navigateToAbout();
        }
    }

    private void setupActionBar(int position) {
        if (mActionBar != null) {
            if (position == 0) {
                mActionBar.setTitle(com.sevtinge.hyperceiler.core.R.string.app_name);
                if (mQuickRestartMenu != null) {
                    mQuickRestartMenu.setVisible(true);
                }
                if (mFunctionSettingMenu != null) {
                    mFunctionSettingMenu.setVisible(true);
                }
            } else if (position == 1) {
                mActionBar.setTitle(R.string.navigation_settings_title);
                if (mQuickRestartMenu != null) {
                    mQuickRestartMenu.setVisible(false);
                }
                if (mFunctionSettingMenu != null) {
                    mFunctionSettingMenu.setVisible(false);
                }
            } else if (position == 2) {
                mActionBar.setTitle(R.string.navigation_about_title);

                if (mQuickRestartMenu != null) {
                    mQuickRestartMenu.setVisible(false);
                }
                if (mFunctionSettingMenu != null) {
                    mFunctionSettingMenu.setVisible(false);
                }
            }
            mActionBarStateMemo.onTabChanged(mActionBar, position);
            selectNavigationItem(position);
        }
    }

    public void navigateToHome() {
        Navigator.get(this).navigate(getUpdateFragmentNavInfo(0));
    }

    public void navigateToSettings() {
        Navigator.get(this).navigate(getUpdateFragmentNavInfo(1));
    }

    public void navigateToAbout() {
        Navigator.get(this).navigate(getUpdateFragmentNavInfo(2));
    }

    private UpdateFragmentNavInfo getUpdateFragmentNavInfo(int page) {
        Bundle args = new Bundle();
        args.putInt(ARG_PAGE, page);
        return new UpdateFragmentNavInfo(1000 + page, getClass(), args);
    }


    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (mViewPager != null) {
            getMenuInflater().inflate(R.menu.home_menu, menu);
        }

        mQuickRestartMenu = menu.findItem(R.id.quick_restart);
        mFunctionSettingMenu = menu.findItem(R.id.function_setting);

        if (!mCurrTab.equals(TabViewModel.TAB_HOME)) {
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
                androidx.fragment.app.Fragment fragment = mViewPagerAdapter.getFragment(mCurrTab, false);
                if (fragment != null) {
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
