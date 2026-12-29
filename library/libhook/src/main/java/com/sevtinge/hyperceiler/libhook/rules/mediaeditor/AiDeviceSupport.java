// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.mediaeditor;

import java.util.ArrayList;
import java.util.List;

/** The editor reads a device list and a separate set of explicit exclusions. */
final class AiDeviceSupport {
    private AiDeviceSupport() {}

    static int legacyParameters(Class<?> type) {
        int count = 0;
        for (var constructor : type.getDeclaredConstructors()) {
            Class<?>[] args = constructor.getParameterTypes();
            if (args.length < 2 || args[0] != String.class || args[1] != List.class) continue;
            if (args.length == 2) return 2;
            if (args.length == 3 && args[2] == List.class) count = 3;
        }
        return count;
    }

    static void includeCurrentDevice(Object[] args, String device) {
        // The four-argument constructor places the URL before both lists.
        // Its default constructor also delegates here, with a blank module.
        if (args == null || args.length != 4 || !(args[0] instanceof String module)
            || module.isBlank() || !(args[1] instanceof String)
            || !(args[2] instanceof List<?> supported) || supported.isEmpty()
            || !(args[3] instanceof List<?> excluded)
            || device == null || device.isBlank() || device.equals("*") || device.equals("unknown")) return;

        for (Object value : excluded) {
            if (!(value instanceof String name) || name.isBlank()
                || name.equals("*") || name.equals(device)) return;
        }
        for (Object value : supported) {
            if (!(value instanceof String name) || name.isBlank()
                || name.equals("*") || name.equals(device)) return;
        }
        // The parser can reuse immutable lists. Never mutate the shared input.
        List<Object> copy = new ArrayList<>(supported);
        copy.add(device);
        args[2] = copy;
    }
}
