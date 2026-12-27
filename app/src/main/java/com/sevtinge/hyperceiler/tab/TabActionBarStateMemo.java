package com.sevtinge.hyperceiler.tab;

import android.content.Context;
import android.graphics.Color;
import android.util.SparseArray;
import android.util.SparseIntArray;
import android.view.View;

import fan.appcompat.app.ActionBar;
import fan.os.Build;

public class TabActionBarStateMemo {

    private int mLastPosition = -1;
    private final SparseIntArray mExpandCache = new SparseIntArray();
    private final SparseArray<Float> mAlphaCache = new SparseArray<>();
    private final SparseIntArray mVisibilityCache = new SparseIntArray();

    private boolean isLockedDevice() {
        return Build.IS_TABLET;
    }

    public void onTabChanged(ActionBar actionBar, int position) {
        if (actionBar == null) return;

        savePreviousState(actionBar);

        if (isLockedDevice()) {
            applyLockedState(actionBar, position);
        } else {
            applyPhoneState(actionBar, position);
        }

        restoreState(actionBar, position);

        mLastPosition = position;
    }

    // ==================== 保存上一个 tab 状态 ====================

    private void savePreviousState(ActionBar actionBar) {
        if (mLastPosition == -1) return;

        View titleView = actionBar.getTitleView(0);
        if (titleView != null) {
            mAlphaCache.put(mLastPosition, titleView.getAlpha());
            mVisibilityCache.put(mLastPosition, titleView.getVisibility());
        }

        // expandState：仅手机保存（平板永远 COLLAPSE，不缓存）
        if (!isLockedDevice() && isResizableTab(mLastPosition)) {
            mExpandCache.put(mLastPosition, actionBar.getExpandState());
        }
    }

    // ==================== 平板：expandState 永远 COLLAPSE ====================

    private void applyLockedState(ActionBar actionBar, int position) {
        actionBar.setExpandState(ActionBar.STATE_COLLAPSE);
        actionBar.setResizable(false);
        applyTitleDefaults(actionBar, position);
    }

    // ==================== 手机：默认 expandState ====================

    private void applyPhoneState(ActionBar actionBar, int position) {
        if (position == 2) {
            actionBar.setExpandState(ActionBar.STATE_COLLAPSE);
            actionBar.setResizable(false);
        } else {
            actionBar.setExpandState(ActionBar.STATE_EXPAND);
            actionBar.setResizable(true);
        }
        applyTitleDefaults(actionBar, position);
    }

    // ==================== 恢复当前 tab 缓存 ====================

    private void restoreState(ActionBar actionBar, int position) {
        // expandState：仅手机恢复（平板永远 COLLAPSE，跳过）
        if (!isLockedDevice() && isResizableTab(position)) {
            int state = mExpandCache.get(position, ActionBar.STATE_AUTO);
            if (state != ActionBar.STATE_AUTO) {
                actionBar.setExpandState(state);
            }
        }

        // alpha + visibility：平板 / 手机都恢复
        View titleView = actionBar.getTitleView(0);
        if (titleView != null) {
            Float alpha = mAlphaCache.get(position);
            if (alpha != null) {
                titleView.setAlpha(alpha);
            }
            int visibility = mVisibilityCache.get(position, defaultVisibility(position));
            if (visibility != defaultVisibility(position)) {
                titleView.setVisibility(visibility);
            }
        }
    }

    // ==================== 工具 ====================

    /** 应用 titleView 的默认 alpha 与 visibility */
    private static void applyTitleDefaults(ActionBar actionBar, int position) {
        View titleView = actionBar.getTitleView(0);
        if (titleView == null) return;
        titleView.setAlpha(defaultAlpha(position));
        titleView.setVisibility(defaultVisibility(position));
    }

    private static float defaultAlpha(int position) {
        return position == 2 ? 0.0f : 1.0f;
    }

    private static int defaultVisibility(int position) {
        return position == 2 ? View.INVISIBLE : View.VISIBLE;
    }

    private static boolean isResizableTab(int position) {
        return position == 0 || position == 1;
    }
}
