// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.nfc;

import java.util.List;
import java.util.function.Predicate;

/** Accessed serially by the NFC worker. Values are flattened ComponentNames. */
final class PaymentSession {
    private String temporary;
    private String restore;

    boolean active() {
        return temporary != null;
    }

    String verifiedPreset() {
        return active() ? restore : null;
    }

    void update(String foreground, String preset, List<String> options, String current,
                Predicate<String> write) {
        if (active() && !temporary.equals(current)) {
            // A manual change made during a session takes precedence on exit.
            temporary = null;
        }

        String target = select(foreground, preset, options, current);
        if (target != null) {
            if (!target.equals(current) && !write.test(target)) return;
            temporary = target.equals(preset) ? null : target;
            restore = preset;
        } else if (active()) {
            String fallback = options.contains(preset) ? preset : restore;
            if (options.contains(fallback) && (fallback.equals(current) || write.test(fallback))) {
                temporary = null;
            }
        }
    }

    /** For several services in one app, prefer the preset, then the current selection. */
    private static String select(String foreground, String preset, List<String> options, String current) {
        if (foreground == null || !options.contains(preset)) return null;
        String prefix = foreground + "/";
        String target = null;
        for (String component : options) {
            if (!component.startsWith(prefix)) continue;
            if (component.equals(preset)) return preset;
            if (target == null || component.equals(current)) target = component;
        }
        return target;
    }
}
