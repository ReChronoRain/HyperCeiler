# SPDX-License-Identifier: AGPL-3.0-or-later
import io
import json
import struct
import unittest
import zipfile

from meter import decode, metrics


def text(value):
    raw = value.encode("utf8")
    return b"R" + struct.pack(">H", len(raw)) + raw


def short(value):
    return b"S" + struct.pack(">h", value)


def node(values):
    return b"M" + b"".join(short(k) + v for k, v in values.items()) + short(0)


def sample(*items):
    table = node({1: text("id"), 2: text("text:textSize"), 3: text("text:text"),
                  4: text("meta:__child__0"), 5: text("layout:width")})
    return short(1) + b"I\0\0\0\0" + node(dict(enumerate(items, 4))) + table


def archive(*blobs):
    result = io.BytesIO()
    with zipfile.ZipFile(result, mode="w") as z:
        z.writestr("other app", b"private")
        for i, b in enumerate(blobs):
            z.writestr(str(i) + " StatusBar", b)
    return result.getvalue()


class MeterTest(unittest.TestCase):
    def test_only_numeric_fields(self):
        data = sample(node({1: text("id/battery_percentage_view"), 2: b"F" + struct.pack(">f", 58.8375),
                            3: text("private"), 5: text("also private")}),
                      node({1: text("id/other"), 3: text("private")}))
        measured = metrics(archive(data))
        self.assertEqual(list(measured), ["battery_percentage_view"])
        fields = measured["battery_percentage_view"]
        self.assertEqual(list(fields), ["text:textSize"])
        self.assertAlmostEqual(fields["text:textSize"], 58.8375, places=4)
        self.assertNotIn("private", json.dumps(measured))

    def test_no_guess_on_ambiguous_inputs(self):
        child = node({1: text("id/battery_icon_container")})
        for data in (archive(), archive(sample(child), sample(child)), archive(sample(child, child)),
                     archive(sample(node({1: text("id/other")})))):
            with self.assertRaises(ValueError):
                metrics(data)

    def test_invalid_data(self):
        for data in (b"Q", b"M", b"R\x00\x10missing", b"R\x00\x00"):
            with self.assertRaises(ValueError):
                list(decode(data))


if __name__ == "__main__":
    unittest.main()
