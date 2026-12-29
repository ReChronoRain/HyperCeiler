// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.mediaeditor;

import java.util.List;

public final class AiDeviceSupportTest {
    static class Two { Two(String module, List<?> list) {} }
    static class Three { Three(String module, List<?> list, List<?> excluded) {} }
    static class Both {
        Both(String name, List<?> list, List<?> denied) {}
        Both(String name, List<?> list) {}
    }
    static class Modern {
        Modern() {}
        Modern(String name, String url, List<?> supported, List<?> excluded) {}
    }
    static void keep(Object[] values, String device) {
        Object[] saved = values.clone();
        AiDeviceSupport.includeCurrentDevice(values, device);
        for (int i = 0; i < values.length; ++i) assert values[i] == saved[i];
    }

    public static void main(String[] args) {
        assert AiDeviceSupport.legacyParameters(Two.class) == 2;
        assert AiDeviceSupport.legacyParameters(Three.class) == 3;
        assert AiDeviceSupport.legacyParameters(Both.class) == 2;
        assert AiDeviceSupport.legacyParameters(Modern.class) == 0;

        for (String device : List.of("phone1", "tablet2")) {
            List<String> supported = List.of("other");
            List<String> denied = List.of("incompatible");
            Object[] fields = {"module", "", supported, denied};
            AiDeviceSupport.includeCurrentDevice(fields, device);
            assert fields[0].equals("module") && fields[1].equals("") && fields[3] == denied;
            assert fields[2].equals(List.of("other", device)) && supported.equals(List.of("other"));
            keep(fields, device);
            keep(new Object[]{"module", "", List.of("*"), denied}, device);
            keep(new Object[]{"module", "", supported, List.of("*")}, device);
            keep(new Object[]{"module", "", supported, List.of(device)}, device);
            keep(new Object[]{"", "", supported, denied}, device);
            keep(new Object[]{"module", "", List.of(), denied}, device);
            keep(new Object[]{"module", "", supported, List.of(1)}, device);
            keep(new Object[]{"module", "", List.of(1), denied}, device);
            keep(new Object[]{"module", supported, denied, ""}, device);
            keep(new Object[]{"module", supported}, device);
            keep(new Object[]{"module", "", supported, denied}, "unknown");
        }
        System.out.println("PASS legacy descriptors and device-local support with explicit exclusions");
    }
}
