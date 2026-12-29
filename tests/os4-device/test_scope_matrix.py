"""Offline regression cases. No adb or system images required."""
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from scope_matrix import PACKAGES, compare, firmware, read_snapshot


class ScopeTest(unittest.TestCase):
    def test_versions_and_sample_hashes(self):
        a, b, c, d, e = PACKAGES[:5]
        left = dict.fromkeys((a, b, c, d), "17")
        right = dict.fromkeys((a, b, c, d, e), "17")
        right[b] = "16"
        rows = {r[0]: r[3] for r in compare(left, right, {c: "1", d: "2"}, {c: "1", d: "3"})}
        self.assertEqual(len(rows), len(PACKAGES))
        self.assertEqual([rows[k] for k in (a, b, c, d, e)],
                         ["仅版本名称相同", "版本名称不同", "APK 一致",
                          "版本名称相同，APK 不同", "至少一方无版本记录"])

    def test_splits_and_unrelated_packages(self):
        name = PACKAGES[-1]
        with TemporaryDirectory() as folder:
            path = Path(folder) / "packages.json"
            path.write_text(json.dumps([{"package": name, "versionName": v} for v in ("2", "2", "1", "")]
                                      + [{"package": "unrelated", "versionName": "3"}]), encoding="utf8")
            rows = firmware(path)
        self.assertEqual(rows[name], "1 | 2")
        self.assertNotIn("unrelated", rows)

    def test_reject_different_scope_and_corrupt_hash(self):
        with TemporaryDirectory() as folder:
            path = Path(folder) / "device.json"
            for snapshot in ({"versions": {}}, {"versions": dict.fromkeys(PACKAGES, "17"),
                                                 "sha256": {PACKAGES[0]: "unknown"}}):
                path.write_text(json.dumps(snapshot), encoding="utf8")
                with self.assertRaises(ValueError):
                    read_snapshot(path)


if __name__ == "__main__":
    unittest.main()
