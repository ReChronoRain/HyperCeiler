// SPDX-License-Identifier: AGPL-3.0-or-later
package org.hc14.os4compare;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.Objects;

/** Read-only UI sampler. Only report the charging label and current battery fields. */
public final class Inspect extends Instrumentation {
    private final StringBuilder report = new StringBuilder();

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    private void visit(AccessibilityNodeInfo node, int depth) {
        if (node == null || depth > 45) return;
        String id = Objects.toString(node.getViewIdResourceName(), "");
        if ("com.android.systemui".contentEquals(Objects.toString(node.getPackageName(), "")) &&
                node.isVisibleToUser() && id.endsWith("/keyguard_indication_text_bottom")) {
            Rect box = new Rect();
            node.getBoundsInScreen(box);
            String label = Objects.toString(node.getText(), "").replace('\n', ' ').trim();
            boolean known = label.matches("[-+.0-9 ℃°C%mAWV/:·已充满电快速超级无线正在中]+");
            report.append("keyguard_indication_text_bottom ").append(box.toShortString())
                    .append(' ').append(known ? label : "[other]").append('\n');
        }
        for (int i = 0; i < node.getChildCount(); i++) visit(node.getChild(i), depth + 1);
    }

    @Override public void onStart() {
        UiAutomation ui = getUiAutomation();
        AccessibilityServiceInfo flags = ui.getServiceInfo();
        flags.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
                | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        ui.setServiceInfo(flags);
        SystemClock.sleep(470);
        BatteryManager bm = getTargetContext().getSystemService(BatteryManager.class);
        report.append("\ncurrent_ua ").append(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW))
                .append('\n');
        for (AccessibilityWindowInfo w : ui.getWindows()) {
            AccessibilityNodeInfo root = w.getRoot();
            if (root != null && "com.android.systemui".equals(root.getPackageName())) visit(root, 0);
        }
        Bundle data = new Bundle();
        data.putString("stream", report.toString());
        finish(-1, data);
    }
}
