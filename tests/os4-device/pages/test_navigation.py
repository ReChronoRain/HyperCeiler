# SPDX-License-Identifier: AGPL-3.0-or-later
"""Offline checks for action labels and recommendation targets. No device required."""
import re
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
APP = ROOT / "app/src/main/res"
CORE = ROOT / "library/core/src/main"
ANDROID = "{http://schemas.android.com/apk/res/android}"


class NavigationTest(unittest.TestCase):
    def test_home_actions_use_their_own_labels(self):
        menu = ET.parse(APP / "menu/home_menu.xml")
        labels = {item.get(ANDROID + "id").split("/")[-1]: item.get(ANDROID + "title")
                  for item in menu.iter("item")}
        self.assertEqual(labels["quick_restart"], "@string/hyperceiler_restart_quick")
        self.assertEqual(labels["function_setting"], "@string/custom_order_title")

    def test_clock_recommendation_has_one_destination(self):
        source = CORE / "java/com/sevtinge/hyperceiler/hooker/systemui/ControlCenterSettings.java"
        match = re.search(
            r'(\w+)\.putString\(":settings:fragment_args_key",\s*"([^"]+)"\);\s*'
            r'mRecommend\.addRecommendView\(getString\(R\.string\.system_ui_statusbar_clock_title\),'
            r'\s*null,\s*StatusBarSettings\.class,\s*\1,',
            source.read_text(encoding="utf-8"))
        self.assertIsNotNone(match)
        screen = ET.parse(CORE / "res/xml/system_ui_status_bar.xml")
        rows = [item for item in screen.iter() if item.get(ANDROID + "key") == match.group(2)]
        self.assertEqual(len(rows), 1)
        self.assertTrue(rows[0].get(ANDROID + "fragment", "").endswith(".NewClockIndicatorSettings"))
        self.assertEqual(rows[0].get(ANDROID + "title"), "@string/system_ui_statusbar_clock_title")


if __name__ == "__main__":
    unittest.main()
