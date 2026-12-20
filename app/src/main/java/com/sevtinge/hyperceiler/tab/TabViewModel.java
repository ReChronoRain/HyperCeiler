package com.sevtinge.hyperceiler.tab;

public class TabViewModel {

    public static final String TAB_HOME = "HOME";
    public static final String TAB_SETTINGS = "SETTINGS";
    public static final String TAB_ABOUT = "ABOUT";
    public static final String[] TABS = {TAB_HOME, TAB_SETTINGS, TAB_ABOUT};

    public static String getTabAt(int position) {
        if (position >= 0) {
            if (position < TABS.length) {
                return TABS[position];
            }
        }
        return null;
    }
}
