#!/usr/bin/env python3
"""Compare Weather APK and optional system ELF files with the production read-only guards."""
# SPDX-License-Identifier: AGPL-3.0-or-later
import argparse
from hashlib import sha256
from pathlib import Path
import re
import struct
import zipfile

ROOT = Path(__file__).resolve().parents[2] / "app/src/main/cpp/targets/weather"
APK = {"Weather": "libweather_app.so", "Dart": "libapp.so"}
SYSTEM = {
    "Flutter": "libhyper_os_flutter.so",
    "Public": "libhyper_os_system_public.so",
    "Private": "libhyper_os_core_system_private.dylib.so",
    "Standard": "libstd.dylib.so",
    "Libc": "libc.so",
}


def segments(data):
    if data[:6] != b"\x7fELF\x02\x01" or struct.unpack_from("<H", data, 18)[0] != 183:
        raise ValueError("Expected little-endian ARM64 ELF")
    start = struct.unpack_from("<Q", data, 32)[0]
    size, count = struct.unpack_from("<HH", data, 54)
    for i in range(count):
        kind, _, offset, va, _, length = struct.unpack_from("<IIQQQQ", data, start + i * size)
        if kind == 1 and offset + length <= len(data):
            yield va, va + length, offset


def compare(data, source, name):
    spans = list(segments(data))
    table = re.search(r"array<Guard(?:Bytes)?,\s*(\d+)>\s+k" + name +
                      r"Guards\s*=\s*\{\{(.*?)\}\};", source, flags=re.S)
    entries = re.findall(r"\{\s*(0x[0-9a-f]+),\s*(k" + name + r"Bytes\d+)", table[2])
    if not entries or len(entries) != int(table[1]):
        raise ValueError(f"Unexpected {name} guard count")
    matched = 0
    for address, label in entries:
        body = re.search(r"array<uint8_t,\s*(\d+)>\s+" + label + r"\s*=\s*\{(.*?)\};", source, flags=re.S)
        expected = bytes(int(x, 16) for x in re.findall(r"0x([0-9a-f]{2})", body[2]))
        if len(expected) != int(body[1]):
            raise ValueError(f"Unexpected length for {label}")
        va = int(address, 16)
        for lo, hi, offset in spans:
            if lo <= va and va + len(expected) <= hi:
                at = offset + va - lo
                matched += data[at:at + len(expected)] == expected
                break
    print(f"  {name} immutable regions {matched}/{len(entries)}")
    return matched == len(entries)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--system-lib64", type=Path, action="append", default=[])
    parser.add_argument("--expect-apk", choices=["match", "mismatch"], required=True)
    parser.add_argument("--expect-system", choices=["match", "mismatch"])
    args = parser.parse_args()
    with zipfile.ZipFile(args.apk) as archive:
        if any(re.fullmatch(r"classes\d*\.dex", path) for path in archive.namelist()):
            raise ValueError("DEX Weather uses a different compatibility path")
        images = {name: archive.read("lib/arm64-v8a/" + path) for name, path in APK.items()}
    # The existing card profile refers to system Flutter, not the APK's bundled copy.
    for name, path in SYSTEM.items():
        files = [folder / path for folder in args.system_lib64 if (folder / path).is_file()]
        if len(files) > 1:
            raise ValueError(f"Ambiguous input for {name}")
        if files:
            images[name] = files[0].read_bytes()
    print(args.apk.name, sha256(args.apk.read_bytes()).hexdigest())
    for name in APK | SYSTEM:
        print(name, sha256(images[name]).hexdigest() if name in images else "not supplied")
    results, system = [], []
    for profile in ("weather", "weather_material", "weather_card", "weather_card_lifetime"):
        source = (ROOT / (profile + "_guard.generated.h")).read_text(encoding="utf-8")
        print(profile)
        for name in re.findall(r"k(\w+)Guards\s*=", source):
            if name not in images:
                continue
            matched = compare(images[name], source, name)
            (results if name in APK else system).append(matched)
    if len(results) != 5 or any(result != (args.expect_apk == "match") for result in results):
        raise SystemExit("Unexpected Weather APK compatibility result")
    if args.expect_system and (not system or any(x != (args.expect_system == "match") for x in system)):
        raise SystemExit("Unexpected supplied system image result")
    print("PASS: expected static comparison. Runtime installation and visual effects untested.")


if __name__ == "__main__":
    main()
