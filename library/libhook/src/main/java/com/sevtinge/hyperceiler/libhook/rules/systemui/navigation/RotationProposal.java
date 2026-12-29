// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.navigation;

import android.view.Display;
import android.view.Surface;
import android.view.View;

import java.util.function.Supplier;

/** 屏幕角度与来自同一次设置读取的建议。无效值只撤销提示，不触发旋转。 */
final class RotationProposal {
    static final RotationProposal HIDDEN = new RotationProposal(-1, false);
    final int rotation;
    final boolean show;

    private RotationProposal(int rotation, boolean show) {
        this.rotation = rotation;
        this.show = show;
    }

    static int current(View view) {
        Display display = view.getDisplay();
        if (display == null) return -1;
        int rotation = display.getRotation();
        return rotation >= Surface.ROTATION_0 && rotation <= Surface.ROTATION_270 ? rotation : -1;
    }

    static RotationProposal read(Supplier<String> source) {
        String value = source.get();
        if (value == null) return HIDDEN;
        int split = value.indexOf(',');
        if (split <= 0) return HIDDEN;
        String direction = value.substring(0, split).trim();
        if (direction.length() != 1) return HIDDEN;
        int rotation = direction.charAt(0) - '0';
        if (rotation < Surface.ROTATION_0 || rotation > Surface.ROTATION_270) return HIDDEN;
        String state = value.substring(split + 1).trim();
        if ("true".equals(state)) return new RotationProposal(rotation, true);
        if ("false".equals(state)) return new RotationProposal(rotation, false);
        return HIDDEN;
    }
}
