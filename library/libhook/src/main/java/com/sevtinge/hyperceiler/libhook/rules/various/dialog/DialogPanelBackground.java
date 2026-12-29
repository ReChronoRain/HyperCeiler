// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.various.dialog;

import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.BlurUtils;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/** One listener per panel and a single cleanup for the entire hook generation. */
final class DialogPanelBackground {
    private final String key;
    // The panel itself holds its listener. Neither the view nor its drawables should
    // be kept alive by the reload queue after a dialog is dismissed.
    private final WeakHashMap<View, WeakReference<Binding>> bindings = new WeakHashMap<>();
    private volatile boolean closed;

    DialogPanelBackground(String key) {
        this.key = key;
        BaseHook.registerHotReloadCleanup(this::close);
    }

    void bind(View panel) {
        if (closed || Looper.myLooper() != Looper.getMainLooper()) return;
        WeakReference<Binding> ref = bindings.get(panel);
        Binding binding = ref == null ? null : ref.get();
        if (binding == null) {
            binding = new Binding();
            panel.addOnAttachStateChangeListener(binding);
            bindings.put(panel, new WeakReference<>(binding));
        }
        if (panel.isAttachedToWindow()) binding.onViewAttachedToWindow(panel);
    }

    private void close() {
        closed = true;
        if (Looper.myLooper() == Looper.getMainLooper()) release();
        else new Handler(Looper.getMainLooper()).post(this::release);
    }

    private void release() {
        bindings.forEach((panel, ref) -> {
            Binding binding = ref.get();
            if (binding != null) {
                panel.removeOnAttachStateChangeListener(binding);
                binding.onViewDetachedFromWindow(panel);
            }
        });
        bindings.clear();
    }

    private final class Binding implements View.OnAttachStateChangeListener {
        private Drawable installed;
        private Drawable previous;

        @Override
        public void onViewAttachedToWindow(View panel) {
            if (closed || (installed != null && panel.getBackground() == installed)) return;
            try {
                Drawable next = BlurUtils.createPanelBackground(panel, key);
                if (closed || next == null) return;
                previous = panel.getBackground();
                installed = next;
                panel.setBackground(next);
            } catch (Exception | LinkageError ignored) {
                // Some host builds lack the requested blur drawable. Preserve their panel.
            }
        }

        @Override
        public void onViewDetachedFromWindow(View panel) {
            if (installed != null && panel.getBackground() == installed) panel.setBackground(previous);
            installed = null;
            previous = null;
        }
    }
}
