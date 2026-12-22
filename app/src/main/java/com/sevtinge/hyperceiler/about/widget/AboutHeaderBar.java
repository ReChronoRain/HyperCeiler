package com.sevtinge.hyperceiler.about.widget;

import android.view.View;
import android.view.WindowInsets;

import androidx.fragment.app.Fragment;

import fan.appcompat.app.ActionBar;
import fan.appcompat.app.AppCompatActivity;

/** Measure the portion of the window chrome actually covering this Fragment. */
final class AboutHeaderBar {
    private final View root;
    private final ActionBar bar;
    private final int[] location = new int[2];
    private boolean bound;
    private View title;
    private float titleAlpha;
    private int titleVisibility;
    private Boolean showing;

    AboutHeaderBar(Fragment fragment, View root) {
        this.root = root;
        bar = fragment.getParentFragment() instanceof fan.appcompat.app.Fragment parent
                ? parent.getActionBar() : fragment.getActivity() instanceof AppCompatActivity host
                ? host.getAppCompatActionBar() : null;
    }

    void start() {
        if (bar == null || bound) return;
        bound = true;
    }

    void stop() {
        if (!bound) return;
        bound = false;
        if (title != null) {
            title.animate().cancel();
            title.setAlpha(titleAlpha);
            title.setVisibility(titleVisibility);
            title = null;
        }
        showing = null;
        bar.recheckOverlayMaskState(false);
    }

    void updateTitle(boolean collapsed) {
        if (!bound) return;
        if (title == null) {
            title = bar.getTitleView(ActionBar.STATE_COLLAPSE);
            if (title == null) return;
            titleVisibility = title.getVisibility();
            titleAlpha = title.getAlpha();
        }
        if (showing != null && showing == collapsed) return;
        boolean initial = showing == null;
        showing = collapsed;
        title.animate().cancel();
        bar.recheckOverlayMaskState(collapsed);
        if (initial) {
            title.setAlpha(collapsed ? 1f : 0f);
            title.setVisibility(collapsed ? View.VISIBLE : View.INVISIBLE);
        } else {
            title.setVisibility(View.VISIBLE);
            title.animate().alpha(collapsed ? 1f : 0f).setDuration(150L).withEndAction(() -> {
                if (!collapsed && title != null) title.setVisibility(View.INVISIBLE);
            }).start();
        }
    }

    boolean syncInsets(AboutHeader header) {
        WindowInsets insets = root.getRootWindowInsets();
        if (insets == null) return false;
        android.graphics.Insets system = insets.getInsets(WindowInsets.Type.systemBars()
                | WindowInsets.Type.displayCutout());
        root.getLocationInWindow(location);
        int rootTop = location[1];
        int top = system.top;
        View toolbar = bound ? bar.getActionBarView() : null;
        if (toolbar != null && toolbar.isShown()) {
            toolbar.getLocationInWindow(location);
            top = Math.max(top, location[1] + toolbar.getHeight());
        }
        int bottom = rootTop + root.getHeight() - root.getRootView().getHeight() + system.bottom;
        return header.applyInsets(Math.max(0, top - rootTop), Math.max(0, bottom));
    }
}
