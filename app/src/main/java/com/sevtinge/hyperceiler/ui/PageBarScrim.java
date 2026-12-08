/*
 * This file is part of HyperCeiler.

 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.

 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.

 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.

 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import com.sevtinge.hyperceiler.common.utils.Os4Appearance;

import java.lang.reflect.Method;

import fan.appcompat.internal.app.widget.ActionBarContainer;
import fan.appcompat.internal.app.widget.ActionBarOverlayLayout;

/**
 * Fades the page action bar background in once the page content scrolls under it.
 */
public final class PageBarScrim {

    private static final float FADE_DP = 12f;
    private static final Method COMPUTE_VERTICAL_OFFSET = resolveVerticalOffsetMethod();

    private PageBarScrim() {
    }

    public static void attach(View pageView) {
        if (pageView == null || !Os4Appearance.isActive(pageView.getContext())) {
            return;
        }
        PageBarBinder binder = new PageBarBinder(pageView);
        pageView.addOnAttachStateChangeListener(binder);
        pageView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> binder.apply());
        if (pageView.isAttachedToWindow()) {
            pageView.post(binder::bindToPage);
        } else {
            pageView.post(binder::apply);
        }
    }

    private static final class PageBarBinder implements View.OnAttachStateChangeListener {

        private final View mPageView;
        private ViewTreeObserver mObserver;
        private final ViewTreeObserver.OnScrollChangedListener mScrollListener = this::apply;
        private final ViewTreeObserver.OnGlobalLayoutListener mLayoutListener = this::apply;
        private ActionBarContainer mContainer;
        private Drawable mBackground;

        private PageBarBinder(View pageView) {
            mPageView = pageView;
        }

        @Override
        public void onViewAttachedToWindow(View v) {
            v.post(this::bindToPage);
        }

        @Override
        public void onViewDetachedFromWindow(View v) {
            if (mObserver != null && mObserver.isAlive()) {
                mObserver.removeOnScrollChangedListener(mScrollListener);
                mObserver.removeOnGlobalLayoutListener(mLayoutListener);
            }
            mObserver = null;
        }

        private void bindToPage() {
            if (mPageView.isAttachedToWindow()) {
                bind(mPageView);
            }
        }

        private void bind(View pageView) {
            ViewTreeObserver observer = pageView.getViewTreeObserver();
            if (mContainer != null && mObserver != null && mObserver.isAlive() && mObserver == observer) {
                apply();
                return;
            }
            if (mObserver != null && mObserver.isAlive()) {
                mObserver.removeOnScrollChangedListener(mScrollListener);
                mObserver.removeOnGlobalLayoutListener(mLayoutListener);
            }
            ActionBarOverlayLayout overlay = findOverlay(pageView);
            if (overlay == null) {
                return;
            }
            View actionBarView = overlay.findViewById(fan.appcompat.R.id.action_bar);
            if (actionBarView == null || !(actionBarView.getParent() instanceof ActionBarContainer container)) {
                return;
            }
            Drawable background = resolveBackground(pageView.getContext(), container);
            if (background == null) {
                return;
            }
            mContainer = container;
            mBackground = background.mutate();
            mBackground.setAlpha(0);
            container.setPrimaryBackground(mBackground);
            container.updateBackground(false);
            mObserver = pageView.getViewTreeObserver();
            mObserver.addOnScrollChangedListener(mScrollListener);
            mObserver.addOnGlobalLayoutListener(mLayoutListener);
            apply();
        }

        private void apply() {
            if (mContainer == null || mBackground == null || !mPageView.isAttachedToWindow()) {
                return;
            }
            View scroller = findVerticalScroller(mPageView);
            int offset = scroller == null ? 0 : verticalOffset(scroller);
            float fade = Math.max(1f, FADE_DP * mPageView.getResources().getDisplayMetrics().density);
            float progress = Math.min(1f, offset / fade);
            mBackground.setAlpha(Math.round(progress * 255f));
            mContainer.invalidate();
        }
    }

    private static ActionBarOverlayLayout findOverlay(View view) {
        while (view != null) {
            if (view instanceof ActionBarOverlayLayout overlay) {
                return overlay;
            }
            view = view.getParent() instanceof View parent ? parent : null;
        }
        return null;
    }

    private static Drawable resolveBackground(Context context, ActionBarContainer container) {
        Drawable current = container.getPrimaryBackground();
        if (isOpaque(current)) {
            return current;
        }
        Drawable themed = resolveThemedDrawable(context, fan.appcompat.R.attr.actionBarBackground);
        if (isOpaque(themed)) {
            return themed;
        }
        return resolveThemedDrawable(context, android.R.attr.windowBackground);
    }

    private static Drawable resolveThemedDrawable(Context context, int attr) {
        TypedValue value = new TypedValue();
        if (!context.getTheme().resolveAttribute(attr, value, true)) {
            return null;
        }
        if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            return new ColorDrawable(value.data);
        }
        return context.getDrawable(value.resourceId);
    }

    private static boolean isOpaque(Drawable drawable) {
        return drawable != null
            && (!(drawable instanceof ColorDrawable colorDrawable) || colorDrawable.getColor() != Color.TRANSPARENT);
    }

    private static View findVerticalScroller(View view) {
        if (view instanceof ViewGroup group) {
            if (group.canScrollVertically(1) || group.canScrollVertically(-1)) {
                return group;
            }
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child.getVisibility() != View.VISIBLE) {
                    continue;
                }
                View scroller = findVerticalScroller(child);
                if (scroller != null) {
                    return scroller;
                }
            }
        }
        return null;
    }

    private static int verticalOffset(View view) {
        if (COMPUTE_VERTICAL_OFFSET != null) {
            try {
                return Math.max(0, (int) COMPUTE_VERTICAL_OFFSET.invoke(view));
            } catch (Exception ignored) {
            }
        }
        return Math.max(0, view.getScrollY());
    }

    private static Method resolveVerticalOffsetMethod() {
        try {
            Method method = View.class.getDeclaredMethod("computeVerticalScrollOffset");
            method.setAccessible(true);
            return method;
        } catch (Exception e) {
            return null;
        }
    }
}