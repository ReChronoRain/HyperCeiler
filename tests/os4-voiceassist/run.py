#!/usr/bin/env python3
"""在主机上核对微信手动翻译范围和两版小爱接口。"""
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
    for name in (key, key + "_desc", "aiasst_force_translation", "aiasst_force_translation_desc"):
        assert strings.findtext(f"string[@name='{name}']")

# 两个入口必须使用同一个持久化开关，分屏限制和全应用选项保持独立。
page = ET.parse(res / "xml/aiasst.xml")
force, = [entry for entry in page.iter("SwitchPreference") if entry.get(android + "key") == "prefs_key_" + key]
assert force.get(android + "defaultValue") == "false"
assert force.get(android + "dependency") is None
assert not any(entry.get(android + "key") == "prefs_key_voiceassist_unlock_screen_trans_blacklist"
               for entry in page.iter("SwitchPreference"))
for attr, name, value in (("title", "aiasst_force_translation", "强制翻译"),
                          ("summary", "aiasst_force_translation_desc", "解除对部分软件翻译限制，如微信等。")):
    assert force.get(android + attr) == "@string/" + name
    assert ET.parse(res / "values-zh-rCN/strings_voiceassist.xml").findtext(f"string[@name='{name}']") == value

compiler = os.environ.get("KOTLINC") or shutil.which("kotlinc")
if not compiler:
    raise SystemExit("请设置 KOTLINC 或将 kotlinc 加入 PATH")
with tempfile.TemporaryDirectory() as directory:
    jar = Path(directory) / "test.jar"
    # 测试临时声明语言类型，避免随仓库保存第三方组件。
    languages = []
    for package, name in (("zq1", "h"), ("zs0", "f")):
        stub = Path(directory) / (package + ".kt")
        stub.write_text(f"package {package}\nclass {name}\n", encoding="utf8")
        languages.append(stub)
    subprocess.run([compiler, source / "WeChatTranslationPolicy.kt", source / "WeChatTranslationApi.kt",
                    here / "PolicyTest.kt", here / "WeChatApiTest.kt", *languages,
                    "-include-runtime", "-d", jar], check=True, timeout=100)
    subprocess.run([Path(os.environ["JAVA_HOME"]) / "bin/java", "-jar", jar],
                   check=True, timeout=20)
