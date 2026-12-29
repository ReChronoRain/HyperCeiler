// SPDX-License-Identifier: AGPL-3.0-or-later
package org.hyperceiler.tests.launcher;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Set;

/** Launcher measurement. Optional on-device edge estimates never export screenshots or labels. */
public final class Inspect extends Instrumentation {
    private static final String HOME = "com.miui.home";
    private static final Set<String> IDS = Set.of("workspace", "screen_content",
            "widget_container", "folder", "icon_icon", "hotseat");
    private boolean workspace;
    private boolean measureEdges;
    private boolean measureIconWidths;
    private final BitSet desktopIcons = new BitSet();
    private final ArrayList<Rect> candidates = new ArrayList<>();
    private final ArrayList<Rect> dockIcons = new ArrayList<>();
    private final StringBuilder rows = new StringBuilder();

    @Override public void onCreate(Bundle options) {
        super.onCreate(options);
        measureEdges = options != null && "yes".equals(options.getString("measureEdges"));
        measureIconWidths = measureEdges && "yes".equals(options.getString("measureIconWidths"));
        start();
    }

    private void visit(AccessibilityNodeInfo node, boolean dock, int depth) {
        if (node == null || depth > 40 || !HOME.equals(node.getPackageName())) return;
        String raw = node.getViewIdResourceName();
        if (raw != null) {
            String key = raw.substring(raw.lastIndexOf('/') + 1);
            dock |= "hotseat".equals(key);
            if (IDS.contains(key) && node.isVisibleToUser()) {
                Rect box = new Rect();
                node.getBoundsInScreen(box);
                if (!box.isEmpty()) {
                    workspace |= "workspace".equals(key);
                    if (measureIconWidths && !dock && "icon_icon".equals(key))
                        desktopIcons.set(candidates.size());
                    if (measureEdges && ("icon_icon".equals(key) || "folder".equals(key)
                            || "widget_container".equals(key))) candidates.add(box);
                    if (measureEdges && dock && "icon_icon".equals(key)) dockIcons.add(box);
                    rows.append("\nview ").append(dock && "icon_icon".equals(key) ? "dock_icon" : key)
                            .append(" ").append(box.left).append(" ").append(box.top)
                            .append(" ").append(box.right).append(" ").append(box.bottom);
                }
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) visit(node.getChild(i), dock, depth + 1);
    }

    private boolean measure(UiAutomation ui) {
        AccessibilityNodeInfo active = ui.getRootInActiveWindow();
        if (active == null || !HOME.equals(active.getPackageName())) return false;
        Bitmap frame = ui.takeScreenshot();
        if (frame == null) return false;
        try {
            active = ui.getRootInActiveWindow();
            if (active == null || !HOME.equals(active.getPackageName())) return false;
            int[] pixels = new int[0];
            for (int i = 0; i < candidates.size(); ++i) {
                Rect box = candidates.get(i);
                int w = box.width(), h = box.height();
                if (box.left < 0 || box.top < 0 || box.right > frame.getWidth()
                        || box.bottom > frame.getHeight() || (long) w * h > 4_000_000L) continue;
                if (pixels.length < w*h) pixels = new int[w*h];
                frame.getPixels(pixels, 0, w, box.left, box.top, w, h);
                int leftOverlap = 0, rightOverlap = 0;
                if (dockIcons.contains(box)) {
                    for (Rect other : dockIcons) {
                        if (other.top != box.top || other.bottom != box.bottom) continue;
                        if (other.left < box.left && other.right < box.right)
                            leftOverlap = Math.max(leftOverlap, other.right - box.left);
                        if (other.left > box.left && other.right > box.right)
                            rightOverlap = Math.max(rightOverlap, box.right - other.left);
                    }
                }
                rows.append("\nedge ").append(i);
                int[] horizontal = EdgeSpan.measure(pixels, w, h, false, leftOverlap, rightOverlap);
                for (int value : horizontal) rows.append(" ").append(value);
                for (int value : EdgeSpan.measure(pixels, w, h, true, leftOverlap, rightOverlap))
                    rows.append(" ").append(value);
                if (desktopIcons.get(i)) {
                    rows.append("\nicon-width ").append(i);
                    for (int value : EdgeSpan.iconWidth(pixels, w, h, horizontal))
                        rows.append(" ").append(value);
                }
            }
            return true;
        } finally {
            frame.recycle();
        }
    }

    @Override public void onStart() {
        UiAutomation ui = getUiAutomation();
        AccessibilityServiceInfo info = ui.getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        ui.setServiceInfo(info);
        SystemClock.sleep(300);
        visit(ui.getRootInActiveWindow(), false, 0);
        Bundle out = new Bundle();
        if (workspace && measureEdges && !measure(ui)) {
            out.putString("stream", "No usable launcher frame\n");
            finish(0, out);
            return;
        }
        out.putString("stream", workspace ? rows.append('\n').toString() : "No visible workspace\n");
        finish(workspace ? -1 : 0, out);
    }
}
