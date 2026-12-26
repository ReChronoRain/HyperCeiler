package com.sevtinge.hyperceiler.tab;

import static com.sevtinge.hyperceiler.tab.TabContentFragment.NAVIGATOR_FRAGMENT_ID_KEY;

import android.os.Bundle;

import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;

import com.sevtinge.hyperceiler.R;

import fan.appcompat.app.Fragment;
import fan.navigator.Navigator;
import fan.navigator.NavigatorStrategy;
import fan.navigator.app.NavigatorActivity;
import fan.navigator.navigatorinfo.NavigatorInfo;
import fan.navigator.navigatorinfo.NavigatorInfoProvider;
import fan.navigator.navigatorinfo.UpdateFragmentNavInfo;

public class HomeBaseActivity extends NavigatorActivity {



    @Override
    public int getBottomTabMenu() {
        return R.menu.bottom_nav_menu;
    }

    @Override
    public NavigatorInfoProvider getBottomTabMenuNavInfoProvider() {
        return navigationId -> {
            Bundle args = new Bundle();
            switch (navigationId) {
                case 1000 -> {
                    args.putInt(NAVIGATOR_FRAGMENT_ID_KEY, 0);
                    return new UpdateFragmentNavInfo(navigationId, getDefaultContentFragment(), args);
                }

                case 1001 -> {
                    args.putInt(NAVIGATOR_FRAGMENT_ID_KEY, 1);
                    return new UpdateFragmentNavInfo(navigationId, getDefaultContentFragment(), args);
                }

                case 1002 -> {
                    args.putInt(NAVIGATOR_FRAGMENT_ID_KEY, 2);
                    return new UpdateFragmentNavInfo(navigationId, getDefaultContentFragment(), args);
                }

                default -> {
                    return null;
                }
            }
        };
    }

    @Override
    public Class<? extends Fragment> getDefaultContentFragment() {
        return TabContentFragment.class;
    }

    @Override
    public int getNavigationOptionMenu() {
        return 0;
    }

    @Override
    public Bundle getNavigatorInitArgs() {
        NavigatorStrategy navigatorStrategy = new NavigatorStrategy();
        navigatorStrategy.setCompactMode(Navigator.Mode.C);
        navigatorStrategy.setRegularMode(Navigator.Mode.NC, Navigator.Mode.NC);
        navigatorStrategy.setLargeMode(Navigator.Mode.NC);
        Bundle bundle = new Bundle();
        bundle.putParcelable("miuix:navigatorStrategy", navigatorStrategy);
        return bundle;
    }

    @Override
    public void onCreateOtherNavigation(Navigator navigator, Bundle bundle) {

    }

    @Override
    public void onCreatePrimaryNavigation(Navigator navigator, Bundle bundle) {
        NavigatorInfo homeInfo = onCreateNavigatorInfo(1000);
        NavigatorInfo settingsInfo = onCreateNavigatorInfo(1001);
        NavigatorInfo aboutInfo = onCreateNavigatorInfo(1002);

        onCreateNavigation(R.string.navigation_home_title, R.drawable.ic_navigation_home, homeInfo);
        onCreateNavigation(R.string.navigation_settings_title, R.drawable.ic_navigation_settings, settingsInfo);
        onCreateNavigation(R.string.navigation_about_title, R.drawable.ic_navigation_about, aboutInfo);

        navigator.navigate(homeInfo);
    }

    private void onCreateNavigation(@StringRes int titleResId, @DrawableRes int iconResId, NavigatorInfo navigatorInfo) {
        newLabel(getString(titleResId), iconResId, navigatorInfo);
    }

    private NavigatorInfo onCreateNavigatorInfo(int navigationId) {
        Bundle args = new Bundle();
        args.putInt(NAVIGATOR_FRAGMENT_ID_KEY, navigationId - 1000);
        return new UpdateFragmentNavInfo(navigationId, getDefaultContentFragment(), args);
    }
}
