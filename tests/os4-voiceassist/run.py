#!/usr/bin/env python3
"""Exercise the manual WeChat translation scope on a JVM."""
# SPDX-License-Identifier: AGPL-3.0-or-later
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET

here = Path(__file__).resolve().parent
library = here.parents[1] / "library"
res = library / "core/src/main/res"
source = library / "libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/voiceassist"
android = "{http://schemas.android.com/apk/res/android}"
key = "voiceassist_wechat_screen_translation"
switches = {s.get(android + "key"): s for s in ET.parse(res / "xml/voiceassist.xml").iter("SwitchPreference")}
assert switches["prefs_key_" + key].get(android + "defaultValue") == "false"
assert switches["prefs_key_voiceassist_unlock_screen_trans_blacklist"].get(android + "defaultValue") == "false"
for locale in ("values", "values-zh-rCN", "values-zh-rTW", "values-zh-rHK"):
    strings = ET.parse(res / locale / "strings_voiceassist.xml")
    for name in (key, key + "_desc"):
        assert strings.findtext(f"string[@name='{name}']")

compiler = os.environ.get("KOTLINC") or shutil.which("kotlinc")
if not compiler:
    raise SystemExit("Set KOTLINC or place kotlinc on PATH")
with tempfile.TemporaryDirectory() as directory:
    jar = Path(directory) / "test.jar"
    subprocess.run([compiler, source / "WeChatTranslationPolicy.kt", here / "PolicyTest.kt",
                    "-include-runtime", "-d", jar], check=True, timeout=100)
    subprocess.run([Path(os.environ["JAVA_HOME"]) / "bin/java", "-jar", jar],
                   check=True, timeout=20)
