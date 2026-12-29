#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Cross-check crash protection against the shipped preference XML using the production Kotlin code."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
SCOPE = ROOT / "library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/safecrash/CrashScope.kt"
XML = ROOT / "app/src/main/res/xml/prefs_settings_safe_mode.xml"

PREFS = """
package com.sevtinge.hyperceiler.common.utils
object PrefsBridge {
    val values = mutableMapOf<String, Boolean>()
    private fun wrap(key: String) = if (key.startsWith("prefs_key_")) key else "prefs_key_" + key
    fun getBoolean(key: String): Boolean = values[wrap(key)] ?: false
    fun removeByApp(key: String) { values.remove(wrap(key)) }
}
"""

PROPS = """
package com.sevtinge.hyperceiler.libhook.utils.api
object PropUtils {
    var value = ""
    fun getProp(key: String, fallback: String): String {
        check(key == "persist.service.hyperceiler.crash.report")
        return value.ifEmpty { fallback }
    }
}
"""

TEST = """
import com.sevtinge.hyperceiler.common.utils.PrefsBridge.values
import com.sevtinge.hyperceiler.libhook.safecrash.CrashScope
import com.sevtinge.hyperceiler.libhook.utils.api.PropUtils

fun main(args: Array<String>) {
    val keys = args.toList().chunked(2).associate { it[0] to it[1] }
    check(keys.size == 5)
    val settings = "com.android.settings"
    val legacy = "prefs_key_settings_safe_mode_enable"
    val canonical = keys.getValue(settings)
    val unknown = "test.unrelated"
    val unrelated = "prefs_key_unrelated"
    values[unrelated] = true
    for ((pkg, xmlKey) in keys) {
        check("prefs_key_" + CrashScope.getSafeModeConfigKey(pkg) == xmlKey)
        val alias = checkNotNull(CrashScope.getAlias(pkg))
        check(CrashScope.getPackageName(alias) == pkg)
        values[xmlKey] = true
        for (candidate in keys.keys + unknown) {
            check(CrashScope.isPackageInSafeModeConfig(candidate) == (candidate == pkg))
        }
        CrashScope.clearSafeModeConfigByApp(pkg)
        check(values == mapOf(unrelated to true))
        PropUtils.value = " , $alias, $alias "
        check(CrashScope.isPackageInSafeModeProp(pkg))
        check(!CrashScope.isPackageInSafeModeConfig(pkg))
        check(!CrashScope.isPackageInSafeModeProp(unknown))
    }

    for (old in listOf(null, false, true)) for (current in listOf(null, false, true)) {
        if (old != null) values[legacy] = old
        if (current != null) values[canonical] = current
        val original = values.toMap()
        check(CrashScope.isPackageInSafeModeConfig(settings) == (old == true || current == true))
        CrashScope.clearSafeModeConfigByApp(unknown)
        check(values == original)
        CrashScope.clearSafeModeConfigByApp(settings)
        check(values == mapOf(unrelated to true))
    }
    PropUtils.value = "settings"
    for (key in keys.values + legacy) values[key] = true
    CrashScope.clearSafeModeConfigByApp(settings)
    check(keys.keys.filter(CrashScope::isPackageInSafeModeConfig).toSet() == keys.keys - settings)
    CrashScope.clearAllSafeModeConfigsByApp()
    check(values == mapOf(unrelated to true))
    check(CrashScope.isPackageInSafeModeProp(settings))
    println("PASS five switch keys, nine legacy combinations, scoped/global resets and independent crash property")
}
"""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--kotlin-home", type=Path, default=os.getenv("KOTLIN_HOME"))
    args = parser.parse_args()
    if not args.kotlin_home:
        parser.error("set KOTLIN_HOME or pass --kotlin-home")
    android = "{http://schemas.android.com/apk/res/android}"
    pairs = [(row.attrib[android + "summary"], row.attrib[android + "key"])
             for row in ET.parse(XML).iter("SwitchPreference")]
    with tempfile.TemporaryDirectory() as tmp:
        base = Path(tmp)
        files = []
        for name, data in (("PrefsBridge", PREFS), ("PropUtils", PROPS), ("Test", TEST)):
            path = base / (name + ".kt")
            path.write_text(data, encoding="utf-8")
            files.append(path)
        jar = base / "cases.jar"
        subprocess.run(["java", "-cp", args.kotlin_home / "lib/*",
                        "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-kotlin-home", args.kotlin_home,
                        "-include-runtime", "-d", jar, SCOPE, *files], check=True)
        subprocess.run(["java", "-jar", jar, *(x for pair in pairs for x in pair)], check=True)


if __name__ == "__main__":
    main()
