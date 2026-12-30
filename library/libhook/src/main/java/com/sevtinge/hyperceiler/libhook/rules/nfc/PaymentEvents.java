// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.nfc;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Only a real foreground edge for a listed owner UID can enqueue work. No IPC here. */
final class PaymentEvents {
    private Map<String, Integer> packages = Map.of();
    private Set<Integer> listedUids = Set.of();
    private final Set<Integer> foreground = new HashSet<>();

    synchronized void reset(Map<String, Integer> candidates, String top) {
        packages = Map.copyOf(candidates);
        listedUids = Set.copyOf(packages.values());
        foreground.clear();
        if (top != null && packages.containsKey(top)) foreground.add(packages.get(top));
    }

    synchronized boolean change(int uid, boolean visible) {
        if (!listedUids.contains(uid)) return false;
        return visible ? foreground.add(uid) : foreground.remove(uid);
    }

    synchronized boolean hasForeground() {
        return !foreground.isEmpty();
    }

    synchronized String match(String top) {
        return top != null && foreground.contains(packages.get(top)) ? top : null;
    }
}
