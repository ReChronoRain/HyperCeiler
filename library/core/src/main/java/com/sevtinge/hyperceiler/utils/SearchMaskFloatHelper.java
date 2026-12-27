package com.sevtinge.hyperceiler.utils;

import android.graphics.Color;

import fan.appcompat.app.ActionBarTransitionListener;
import fan.nestedheader.widget.NestedHeaderLayout;

public final class SearchMaskFloatHelper {

    private SearchMaskFloatHelper() {}

    public interface ExtraAction {
        /** @param contentNotCovered 原始语义值（已还原，非取反后的值） */
        void onApply(boolean contentNotCovered);
    }

    public static void applySearchMaskAndFloat(boolean contentNotCovered, ExtraAction extraAction) {
        if (extraAction != null) {
            extraAction.onApply(contentNotCovered);
        }
    }

    public static void applySearchMaskAndFloat(boolean contentNotCovered) {
        applySearchMaskAndFloat(contentNotCovered, null);
    }

    public static ActionBarTransitionListener createListener(ExtraAction extraAction) {
        return new ActionBarTransitionListener() {
            @Override public void onActionBarResizing(int toState, float collapseRatio, int heightGap) {}
            @Override public void onExpandStateChanged(int newState) {}
            @Override public void onOverlayMaskStateChanged(boolean contentNotCovered) {
                applySearchMaskAndFloat(!contentNotCovered, extraAction);
            }
        };
    }
}
