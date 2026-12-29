# SPDX-License-Identifier: AGPL-3.0-or-later
"""Keep labels, initial values and saved choices consistent for Fan sliders."""
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[2] / "library/core/src/main/res/xml"
ANDROID = "{http://schemas.android.com/apk/res/android}"
APP = "{http://schemas.android.com/apk/res-auto}"


def check(page):
    seen = set()
    for node in page.iter():
        if node.tag not in ("SeekBarPreferenceCompat", "fan.preference.SeekBarPreferenceCompat",
                            "com.sevtinge.hyperceiler.prefs.SeekBarPreferenceNoTitle"):
            continue
        key = node.get(ANDROID + "key")
        raw = node.get(ANDROID + "defaultValue")
        if raw is None or node.get(APP + "defaultValueTitle") != "@string/array_default":
            continue
        # AndroidX reads the initial value. Fan decides where to show the default label
        # from its own attribute, falling back to zero clamped to the slider bounds.
        low, high = int(node.get(APP + "minValue", "0")), int(node.get(APP + "maxValue", "10"))
        label = min(high, max(low, int(node.get(APP + "defaultValue", "0"))))
        assert label == int(raw), (key, label, raw)
        seen.add(key)
    return seen


if __name__ == "__main__":
    for layout, key in (
        ("gallery", "gallery_enable_un_privacy_watermark_value"),
        ("barrage", "barrage_custom_barrage_length"),
        ("home_layout", "home_layout_workspace_padding_top"),
        ("home_title_new", "home_layout_widget_scale"),
    ):
        assert "prefs_key_" + key in check(ElementTree.parse(ROOT / (layout + ".xml")))
    print("PASS Fan slider labels match the initial values")
