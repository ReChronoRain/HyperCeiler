package com.sevtinge.hyperceiler.utils;

import android.util.SparseArray;
import android.util.SparseIntArray;

import fan.appcompat.app.ActionBar;
import fan.os.Build;

public class TabActionBarStateMemo {


    private int mLastPosition = -1;
    private final SparseIntArray mCache = new SparseIntArray();

    private boolean isLockedDevice() {
        return Build.IS_TABLET;
    }

    public void onTabChanged(ActionBar actionBar, int position, boolean z) {
        if (actionBar != null) {
            if (isLockedDevice()) {
                applyTabActionBarState(actionBar, position);
            } else {
                saveLastTabState(actionBar, z);
                applyTabActionBarState(actionBar, position);
                restoreTabState(actionBar, position);
            }
            mLastPosition = position;
        }
    }


    public void applyTabActionBarState(ActionBar actionBar, int position) {
        if (actionBar != null && !isLockedDevice()) {
            if (position == 2) {
                actionBar.setExpandState(ActionBar.STATE_COLLAPSE);
                actionBar.setResizable(false);
            } else {
                actionBar.setResizable(true);
            }
        }
    }

    private void restoreTabState(ActionBar actionBar, int position) {
        if (isResizableTab(position)) {
            int state = mCache.get(position, ActionBar.STATE_AUTO);
            if (state != ActionBar.STATE_AUTO) {
                actionBar.setExpandState(state);
            }
        }
    }

    private void saveLastTabState(ActionBar actionBar, boolean isCollapse) {
        if (mLastPosition != -1 && isResizableTab(mLastPosition)) {
            int expandState = actionBar.getExpandState();
            if (expandState == ActionBar.STATE_EXPAND && isCollapse) {
                expandState = ActionBar.STATE_COLLAPSE;
            }
            mCache.put(mLastPosition, expandState);
        }
    }


    private static boolean isResizableTab(int position) {
        return position == 0 || position == 1;
    }
}
