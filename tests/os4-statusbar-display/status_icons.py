# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the production status icon rule against framework-free ROM list fixtures."""
from pathlib import Path
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
RULE = (HERE.parents[1] / "library/libhook/src/main/java/com/sevtinge/hyperceiler/"
        "libhook/rules/systemui/statusbar/icon/all/StatusBarIcon.java")
STUBS = {
    "BaseHook.java": """
package com.sevtinge.hyperceiler.libhook.base;

public abstract class BaseHook {
    public static Class<?> manager;
    public static Class<?> findClassIfExists(String name) {
        if (!name.equals("com.android.systemui.statusbar.phone.MiuiIconManagerUtils"))
            throw new AssertionError(name);
        return manager;
    }
    public static Object getStaticObjectField(Class<?> cls, String name) {
        try {
            return cls.getField(name).get(null);
        } catch (ReflectiveOperationException e) {
            throw new NoSuchFieldError(name);
        }
    }
    public abstract void init();
}
""",
    "DeviceHelper.java": """
package com.sevtinge.hyperceiler.libhook.utils.api;

public class DeviceHelper {
    public static class System {
        public static boolean modern;
        public static boolean isMoreHyperOSVersion(float v) {
            if (v != 4f) throw new AssertionError();
            return modern;
        }
    }
}
""",
    "PrefsBridge.java": """
package com.sevtinge.hyperceiler.common.utils;

import java.util.HashMap;
import java.util.Map;

public class PrefsBridge {
    public static final Map<String, Integer> prefs = new HashMap<>();
    public static int getStringAsInt(String name, int fallback) {
        return prefs.getOrDefault(name, fallback);
    }
}
"""
}


def main():
    with tempfile.TemporaryDirectory() as path:
        dest = Path(path)
        for name, content in STUBS.items():
            (dest / name).write_text(content, encoding="utf-8")
        subprocess.run(["javac", "-encoding", "UTF-8", "-d", dest, RULE,
                        HERE / "StatusBarIconTest.java", *dest.glob("*.java")], check=True)
        subprocess.run(["java", "-ea", "-cp", dest, "StatusBarIconTest"], check=True)


if __name__ == "__main__":
    main()
