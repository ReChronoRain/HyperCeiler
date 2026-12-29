# SPDX-License-Identifier: AGPL-3.0-or-later
"""Read only battery layout metrics from Android's visible window dump."""
import argparse
import io
import json
from pathlib import Path
import struct
import subprocess
import zipfile

TYPES = {code: struct.Struct(">" + fmt) for code, fmt in
         zip(b"ZBSIJFD", ("?", "b", "h", "i", "q", "f", "d"))}
TARGETS = ("battery_percentage_container", "battery_percentage_view",
           "battery_percentage_mark_view", "battery_icon_container", "battery_image",
           "hollow_battery_image", "battery_charge_out_image")
METRICS = ("layout:left", "layout:top", "layout:width", "layout:height",
           "misc:visibility", "padding:paddingLeft",
           "padding:paddingTop", "padding:paddingRight", "padding:paddingBottom",
           "text:textSize", "text:scaledTextSize", "text:typefaceStyle")


def decode(data):
    """Decode the typed values and trailing property key table in ViewHierarchyEncoder."""
    pos = 0

    def read(depth=0):
        nonlocal pos
        if depth > 128 or pos >= len(data):
            raise ValueError("Invalid view stream")
        code = data[pos]
        pos += 1
        if code in TYPES:
            fmt = TYPES[code]
            value = fmt.unpack_from(data, pos)[0]
            pos += fmt.size
            return value
        if code == ord("R"):
            length = struct.unpack_from(">H", data, pos)[0]
            pos += 2
            if length > len(data) - pos:
                raise ValueError("Truncated string")
            pos += length
            return data[pos-length:pos].decode("utf-8", errors="replace")
        if code == ord("M"):
            item = {}
            while True:
                key = read(depth+1)
                if type(key) is not int:
                    raise ValueError("Invalid key")
                if key == 0:
                    return item
                item[key] = read(depth+1)
        raise ValueError("Unknown tag %02x at %d" % (code, pos-1))

    values = []
    while pos < len(data):
        values.append(read())
    if not values or not isinstance(values[-1], dict):
        raise ValueError("Missing property table")
    names = values.pop()

    def walk():
        stack = values[::-1]
        while stack:
            value = stack.pop()
            if isinstance(value, dict):
                stack.extend(v for v in value.values() if isinstance(v, dict))
                yield {names.get(k): v for k, v in value.items() if not isinstance(v, dict)}
    return walk()


def metrics(blob):
    with zipfile.ZipFile(io.BytesIO(blob)) as archive:
        bars = [entry for entry in archive.infolist() if entry.filename.split()[-1:] == ["StatusBar"]]
        if len(bars) != 1:
            raise ValueError("Expected one visible StatusBar window")
        nodes = decode(archive.read(bars[0]))
    rows = {}
    for node in nodes:
        key = str(node.get("meta:__id__", node.get("id", ""))).rsplit("/", 1)[-1]
        if key not in TARGETS:
            continue
        if key in rows:
            raise ValueError("Ambiguous battery view " + key)
        rows[key] = {k: node[k] for k in METRICS if k in node and isinstance(node[k], (int, float))}
    if not rows:
        raise ValueError("Missing battery views")
    return rows


def capture(adb, serial):
    # Keep the ZIP in memory. Never save text, screenshots, other windows or app names.
    return metrics(subprocess.check_output(
        [adb, "-s", serial, "exec-out", "cmd", "window", "dump-visible-window-views"], timeout=20))


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--out", type=Path)
    args = parser.parse_args()
    result = json.dumps(capture(args.adb, args.serial), indent=2, allow_nan=False)
    if args.out:
        args.out.write_text(result + "\n", encoding="utf8")
    else:
        print(result)
