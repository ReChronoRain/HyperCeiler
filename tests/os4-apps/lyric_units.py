# SPDX-License-Identifier: AGPL-3.0-or-later
"""Validate the four lyric display units and the unchanged stored ranges without a device."""
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[2] / "library"
ANDROID = "{http://schemas.android.com/apk/res/android}"
APP = "{http://schemas.android.com/apk/res-auto}"
XML = "core/src/main/res/xml/system_ui_status_bar_music.xml"


def check(page):
    # Values correspond to SP in MusicBaseHook, and speed, delay and final padding in FocusNotifLyric.
    for key, minimum, default, maximum, divisor, unit in (
        ("size_n", 8, 15, 32, 1, "%s sp"),
        ("speed", 5, 18, 48, 10, "%.1f x"),
        ("scroll_delay", 3, 12, 24, 10, "%.1f s"),
        ("width", 0, 0, 32, 1, "%s px"),
    ):
        pref = "prefs_key_system_ui_statusbar_music_" + key
        node, = [el for el in page.iter() if el.get(ANDROID + "key") == pref]
        assert node.tag in ("SeekBarPreferenceCompat", "fan.preference.SeekBarPreferenceCompat"), pref
        assert node.get(APP + "format") == unit, pref
        assert node.get(APP + "defaultValueTitle") == "@string/array_default", pref
        assert int(node.get(APP + "dividerValue", "1")) == divisor, pref
        assert tuple(int(node.get(APP + k)) for k in
                     ("minValue", "defaultValue", "maxValue", "stepValue")) == (minimum, default, maximum, 1), pref


if __name__ == "__main__":
    check(ElementTree.parse(ROOT / XML))
    print("PASS lyric size, multiplier, delay, end padding and all stored ranges")
