// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen;

import android.view.View;
import android.view.ViewTreeObserver;

import java.util.ArrayList;

/** Hide only the ordinary content of one MIUI keyguard header. */
final class KeyguardBarContent implements View.OnAttachStateChangeListener,
        ViewTreeObserver.OnPreDrawListener {
    private final View header;
    private final View[] targets;
    private final boolean[] hidden = new boolean[3];
    private final ArrayList<View> chain = new ArrayList<>();
    private final ArrayList<View> parents = new ArrayList<>();
    private ViewTreeObserver observer;
    private boolean disposed;

    private KeyguardBarContent(View header, View left, View icons, View battery) {
        this.header = header;
        targets = new View[] {left, icons, battery};
    }

    private static View find(View root, String name) {
        int id = root.getResources().getIdentifier(name, "id", "com.android.systemui");
        return id == 0 ? null : root.findViewById(id);
    }

    private static boolean inside(View child, View parent) {
        for (View current = child; current != null; ) {
            if (current == parent) return true;
            if (!(current.getParent() instanceof View next)) break;
            current = next;
        }
        return false;
    }

    private boolean rememberPath(View view) {
        while (view != header) {
            if (!(view.getParent() instanceof View parent)) return false;
            if (chain.contains(view)) break;
            chain.add(view);
            parents.add(parent);
            view = parent;
        }
        return true;
    }

    static KeyguardBarContent bind(View root) {
        View left = find(root, "keyguard_left_frame");
        View icons = find(root, "statusIcons");
        View battery = find(root, "battery");
        View prompt = find(root, "prompt_container");
        View privacy = find(root, "home_privacy_container");
        if (left == null || icons == null || battery == null || prompt == null || privacy == null
                || left.getParent() != prompt.getParent() || icons.getParent() != battery.getParent()
                || privacy.getParent() != icons.getParent()) return null;

        KeyguardBarContent binding = new KeyguardBarContent(root, left, icons, battery);
        // A different layout must never hide a privacy indicator, prompt or user switcher.
        View[] keep = {prompt, privacy, find(root, "privacy_area"), find(root, "privacy_container"),
            find(root, "user_switcher_container")};
        for (View target : binding.targets) {
            if (target == root || !binding.rememberPath(target)) return null;
            for (View item : keep) {
                if (inside(item, target)) return null;
            }
        }
        for (View item : keep) {
            if (item != null && !binding.rememberPath(item)) return null;
        }
        root.addOnAttachStateChangeListener(binding);
        if (root.isAttachedToWindow()) binding.onViewAttachedToWindow(root);
        return binding;
    }

    @Override
    public void onViewAttachedToWindow(View view) {
        if (disposed || observer != null) return;
        observer = view.getViewTreeObserver();
        observer.addOnPreDrawListener(this);
        onPreDraw();
    }

    @Override
    public boolean onPreDraw() {
        // MIUI's focus animation and the status binder can both make children visible
        // again after inflation. Do not invalidate an already hidden view.
        if (observer == null || !header.isShown()) return true;
        // Stop overriding visibility if the host moves a protected child.
        for (int i = 0; i < chain.size(); i++) {
            if (chain.get(i).getParent() != parents.get(i)) {
                dispose();
                return true;
            }
        }
        for (int i = 0; i < targets.length; i++) {
            View child = targets[i];
            if (child.getVisibility() == View.VISIBLE) {
                child.setVisibility(View.INVISIBLE);
                hidden[i] = true;
            } else if (child.getVisibility() == View.GONE) {
                hidden[i] = false;
            }
        }
        return true;
    }

    @Override
    public void onViewDetachedFromWindow(View view) {
        if (observer != null && observer.isAlive()) observer.removeOnPreDrawListener(this);
        observer = null;
        for (int i = 0; i < targets.length; i++) {
            View child = targets[i];
            if (hidden[i] && child.getVisibility() == View.INVISIBLE && inside(child, header)) {
                child.setVisibility(View.VISIBLE);
            }
            hidden[i] = false;
        }
    }

    void dispose() {
        if (disposed) return;
        disposed = true;
        header.removeOnAttachStateChangeListener(this);
        onViewDetachedFromWindow(header);
    }
}
