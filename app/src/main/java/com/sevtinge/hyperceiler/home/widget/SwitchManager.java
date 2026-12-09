package com.sevtinge.hyperceiler.home.widget;

import android.content.Context;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.sevtinge.hyperceiler.R;
import com.sevtinge.hyperceiler.common.utils.Os4Appearance;

import fan.cardview.HyperCardView;
import fan.core.utils.HyperMaterialUtils;
import fan.core.utils.MaterialDayNightConfig;
import fan.core.utils.RomUtils;
import fan.theme.token.BloomStrokeToken;
import fan.theme.token.ColorBlendToken;
import fan.theme.token.MaterialDayNightToken;
import fan.theme.token.MaterialToken;
import fan.theme.token.hypermaterial.Mask;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ScrollView;

import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.RecyclerView;

import java.util.Map;
import java.util.WeakHashMap;

public class SwitchManager {

    private final Context mContext;
    private final ViewGroup mParent;
    private SwitchView mSwitchView;
    private final Map<View, Integer> mBaseBottomPaddings = new WeakHashMap<>();
    private final Map<ViewGroup, Boolean> mOriginalClipToPadding = new WeakHashMap<>();

    private HomeViewPage2 lastPager;
    private long lastLayoutRevision;
    private int lastInset;
    private boolean isFloatingStyle;
    private OnSwitchChangeListener mUserListener;

    public SwitchManager(ViewGroup parent) {
        mParent = parent;
        mContext = parent.getContext();
    }

    public boolean isFloatingStyle() {
        return isFloatingStyle;
    }

    /**
     * 初始化并挂载视图
     */
    public void addSwitchView(int menuRes, NavigationStyle style) {
        if (mSwitchView == null) {
            mSwitchView = (SwitchView) LayoutInflater.from(mContext)
                .inflate(R.layout.switch_card_view, mParent, false);
            if (mUserListener != null) {
                mSwitchView.setOnSwitchChangeListener(mUserListener);
            }

            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            );

            mParent.addView(mSwitchView, lp);
            if (Os4Appearance.isActive(mContext)) {
                mSwitchView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updatePageClearance());
                mParent.getViewTreeObserver().addOnGlobalLayoutListener(this::updatePageClearance);
            }

            ViewCompat.requestApplyInsets(mSwitchView);
        }

        mSwitchView.inflateMenu(menuRes);
        setFloatingStyle(style == NavigationStyle.CAPSULE_ICON);
    }

    /**
     * 统一入口：切换样式
     */
    public void setFloatingStyle(boolean useFloating) {
        this.isFloatingStyle = useFloating;
        if (mSwitchView != null) {
            mSwitchView.updateStyle(useFloating ? NavigationStyle.CAPSULE_ICON : NavigationStyle.BOTTOM_LABEL);
            updatePageClearance();
        }
    }

    /**
     * 外部控制选中：按索引
     */
    public void setSelectedPosition(int position, boolean notify) {
        if (mSwitchView != null) {
            mSwitchView.setSelectedTab(position, notify);
        }
    }

    /**
     * 外部控制选中：按 Menu ID
     */
    public void setSelectedItemId(int itemId, boolean notify) {
        if (mSwitchView != null) {
            int pos = mSwitchView.getPositionById(itemId);
            if (pos != -1) mSwitchView.setSelectedTab(pos, notify);
        }
    }

    /**
     * 代理设置监听器
     */
    public void setOnSwitchChangeListener(OnSwitchChangeListener listener) {
        mUserListener = listener;
        if (mSwitchView != null) {
            mSwitchView.setOnSwitchChangeListener(listener);
        }
    }

    public void show() {
        if (mSwitchView != null) mSwitchView.setVisibility(View.VISIBLE);
        updatePageClearance();
    }

    public void hide() {
        if (mSwitchView != null) mSwitchView.setVisibility(View.GONE);
        updatePageClearance();
    }

    private void updatePageClearance() {
        if (mSwitchView == null || !Os4Appearance.isActive(mContext)) return;
        View pager = mParent.findViewById(R.id.vp_fragments);
        if (pager == null) return;
        if (pager.getLayoutParams() instanceof FrameLayout.LayoutParams params
            && params.bottomMargin != 0) {
            params.bottomMargin = 0;
            pager.setLayoutParams(params);
        }
        int inset = isFloatingStyle && mSwitchView.getVisibility() == View.VISIBLE
            ? mSwitchView.getFloatingContentInset() : 0;
        if (pager instanceof HomeViewPage2 homePager) {
            long revision = homePager.getLayoutRevision();
            if (homePager == lastPager && revision == lastLayoutRevision && inset == lastInset) return;
            lastPager = homePager;
            lastLayoutRevision = revision;
            lastInset = inset;
        }
        applyBottomInset(pager, inset);
    }

    /**
     * Lets page content scroll behind the floating bar while keeping the last
     * entries reachable above it.
     */
    private void applyBottomInset(View view, int extra) {
        if (view instanceof RecyclerView || view instanceof NestedScrollView
            || view instanceof ScrollView) {
            Integer base = mBaseBottomPaddings.get(view);
            if (base == null) {
                base = view.getPaddingBottom();
                mBaseBottomPaddings.put(view, base);
            }
            ViewGroup scroller = (ViewGroup) view;
            if (extra > 0 && scroller.getClipToPadding()) {
                mOriginalClipToPadding.put(scroller, true);
                scroller.setClipToPadding(false);
            } else if (extra == 0 && mOriginalClipToPadding.remove(scroller) != null) {
                scroller.setClipToPadding(true);
            }
            int target = base + extra;
            if (view.getPaddingBottom() != target) {
                view.setPadding(view.getPaddingLeft(), view.getPaddingTop(),
                    view.getPaddingRight(), target);
            }
            return;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                applyBottomInset(group.getChildAt(i), extra);
            }
        }
    }

    public SwitchView getSwitchView() {
        return mSwitchView;
    }
}
