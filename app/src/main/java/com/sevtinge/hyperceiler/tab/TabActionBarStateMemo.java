package com.sevtinge.hyperceiler.tab;

import android.content.Context;
import android.graphics.Color;
import android.util.SparseArray;
import android.util.SparseIntArray;
import android.view.View;

import fan.appcompat.app.ActionBar;
import fan.os.Build;

import android.util.SparseArray;
import android.util.SparseIntArray;
import android.view.View;

import com.sevtinge.hyperceiler.R;

public class TabActionBarStateMemo {

    private int mLastPosition = -1;
    private final SparseIntArray mCache = new SparseIntArray();
    private final SparseArray<Float> mAlphaCache = new SparseArray<>();

    private boolean isLockedDevice() {
        return Build.IS_TABLET;
    }

    public void onTabChanged(Context context, ActionBar actionBar, int position) {
        if (actionBar == null) return;

        // alpha 通用：平板/手机都走这套保存/恢复逻辑
        handleTabAlphaTransition(actionBar, position);

        if (isLockedDevice()) {
            // 平板：默认 COLLAPSE，不做展开状态缓存
            applyPadTabActionBarState(context, actionBar, position);
        } else {
            // 手机：保存上一个 tab 状态 → 恢复当前 tab 缓存状态
            saveLastTabState(actionBar);
            applyTabActionBarState(actionBar, position);
            restoreTabState(actionBar, position);
        }

        mLastPosition = position;
    }

    /**
     * alpha 切换逻辑：
     *  1) 离开 position 2 -> 保存当前 alpha，并把 alpha 设为 1.0f
     *  2) 进入 position 2 -> 恢复之前保存的 alpha（首次进入用 0.0f）
     *  3) 0/1 之间切换或首次 -> alpha 保持 1.0f
     */
    private void handleTabAlphaTransition(ActionBar actionBar, int position) {
        View actionBarView = actionBar.getTitleView(0);
        if (actionBarView == null) return;

        if (mLastPosition == 2 && position != 2) {
            // 离开 position 2：保存当前 alpha
            mAlphaCache.put(2, actionBarView.getAlpha());
            actionBarView.setAlpha(1.0f);
        } else if (position == 2) {
            // 进入 position 2：恢复之前保存的 alpha，首次默认 0.0f
            Float saved = mAlphaCache.get(2);
            actionBarView.setAlpha(saved != null ? saved : 0.0f);
        } else {
            // 0/1 之间切换或首次进入：alpha 固定为 1.0f
            actionBarView.setAlpha(1.0f);
        }
    }

    /**
     * 手机端：应用当前 tab 的默认 ActionBar 状态
     *  - position 2：强制 COLLAPSE，不可调整
     *  - position 0/1：resizable=true，expandState=EXPAND
     *    （若随后 restoreTabState 命中缓存，会用缓存值覆盖这里）
     */
    public void applyTabActionBarState(ActionBar actionBar, int position) {
        if (actionBar == null || isLockedDevice()) return;

        if (position == 2) {
            actionBar.setExpandState(ActionBar.STATE_COLLAPSE);
            actionBar.setResizable(false);
        } else {
            actionBar.setResizable(true);
            // 强制展开：覆盖 AboutFragment 预加载时留下的 COLLAPSE
            actionBar.setExpandState(ActionBar.STATE_EXPAND);
        }
        actionBar.setMaskColor(Color.TRANSPARENT);
    }

    /**
     * 平板端：所有位置默认 COLLAPSE；position 2 不可调整
     */
    public void applyPadTabActionBarState(Context context, ActionBar actionBar, int position) {
        if (actionBar == null) return;

        actionBar.setExpandState(ActionBar.STATE_COLLAPSE);
        actionBar.setResizable(false);
        actionBar.setMaskColor(context.getColor(com.sevtinge.hyperceiler.core.R.color.main_bg_color));
    }

    /**
     * 手机端：恢复当前 tab 之前缓存的 expandState
     *  - 只对可调整 tab（0/1）生效
     *  - 缓存为空（STATE_AUTO）时不覆盖，保留 applyTabActionBarState 设的 EXPAND
     */
    private void restoreTabState(ActionBar actionBar, int position) {
        int state = mCache.get(position, ActionBar.STATE_AUTO);
        if (isResizableTab(position) && state != ActionBar.STATE_AUTO) {
            actionBar.setExpandState(state);
        }
    }

    /**
     * 手机端：保存上一个可调整 tab 的 expandState 到缓存
     */
    private void saveLastTabState(ActionBar actionBar) {
        if (mLastPosition != -1 && isResizableTab(mLastPosition)) {
            mCache.put(mLastPosition, actionBar.getExpandState());
        }
    }

    private static boolean isResizableTab(int position) {
        return position == 0 || position == 1;
    }
}
