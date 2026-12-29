#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Check declared instance methods used by QS colors in a local SystemUI plugin."""
import argparse
import json
import re
import subprocess
import sys
from collections import Counter, defaultdict
from pathlib import Path

PREFIX = "Lmiui/systemui/controlcenter/qs/tileview/"
TILE, ICON, CARD = "QSTileItemIconView", "QSCardItemIconView", "QSCardItemView"
STATE = "Lcom/android/systemui/plugins/qs/QSTile$State;"
DRAWABLE = "Landroid/graphics/drawable/Drawable;"
REQUIRED = {
    (TILE, "updateIconInternal"): f"({STATE}ZZZZ)V",
    (TILE, "drawableTint"): f"({STATE}{DRAWABLE})V",
    (TILE, "getApplyBlendStyle"): "()Z",
    (TILE, "getActiveBackgroundDrawable"): f"({STATE}){DRAWABLE}",
    (ICON, "setIcon"): f"({STATE}Z)V",
    (ICON, "getIconView"): "()Landroid/widget/ImageView;",
    (CARD, "updateBackground"): "(ZZ)V",
    (CARD, "getBackgroundBlendEnabled"): "()Z",
    (CARD, "setEnabledBg"): f"({DRAWABLE})V",
    (CARD, "updateState"): f"({STATE}ZZ)V",
    (CARD, "getBinding"): "()Lmiui/systemui/controlcenter/databinding/QsCardItemViewBinding;",
}
OLD_ICON = (TILE, "updateIcon")
OLD_BG = (CARD, "updateBackground")
OWNERS = {PREFIX + c + ";": c for c in (TILE, ICON, CARD)}
# Static, bridge, native, abstract and synthetic methods are not the concrete targets.
EXCLUDE = 0x8 | 0x40 | 0x100 | 0x400 | 0x1000
CLASS = re.compile(r"\s*Class descriptor\s*:\s*'([^']+)'")
SECTION = re.compile(r"\s*(Static fields|Instance fields|Direct methods|Virtual methods)\s*-")
MEMBER = re.compile(r"\s*#\d+\s*:\s*\(in ([^)]+)\)")
VALUE = re.compile(r"\s*(name|type)\s*:\s*'([^']+)'")
ACCESS = re.compile(r"\s*access\s*:\s*(0x[0-9a-fA-F]+)\b")


def inspect_dump(lines):
    """Stream plain dexdump. Only declarations under the exact owning class count."""
    classes, methods = Counter(), defaultdict(list)
    owner = key = desc = None
    in_methods = declared = False
    for line in lines:
        if "Class descriptor" in line:
            match = CLASS.match(line)
            owner = match[1] if match and match[1] in OWNERS else None
            if owner:
                classes[OWNERS[owner]] += 1
            in_methods = declared = False
        if not owner:
            continue
        section = SECTION.match(line)
        if section:
            in_methods = section[1].endswith("methods")
            declared = False
        elif in_methods:
            member = MEMBER.match(line)
            if member:
                declared = member[1] == owner
                key = desc = None
            elif declared:
                value = VALUE.match(line)
                if value and value[1] == "name":
                    key = (OWNERS[owner], value[2])
                elif value:
                    desc = value[2]
                elif (flags := ACCESS.match(line)):
                    if (key in REQUIRED or key == OLD_ICON) and desc and desc.startswith("("):
                        methods[key].append((desc, int(flags[1], 16)))
                    declared = False

    def exact(key, expected):
        return sum(d == expected and not f & EXCLUDE for d, f in methods.get(key, ())) == 1

    missing, wrong = [], {}
    for key, expected in REQUIRED.items():
        label = ".".join(key)
        if not methods.get(key):
            missing.append(label)
        elif not exact(key, expected):
            wrong[label] = dict(expected=expected, found=[
                dict(descriptor=d, flags=hex(f)) for d, f in methods[key]
            ])
    duplicates = sorted(c for c in classes if classes[c] > 1)
    legacy = (exact(OLD_ICON, f"({STATE}ZZ)V") and exact(OLD_BG, "()V")
              and (TILE, "updateIconInternal") not in methods and len(methods[OLD_BG]) == 1
              and set(wrong) == {".".join(OLD_BG)})
    if not classes or not methods:
        status = "unrecognized"
    elif duplicates:
        status = "mismatch"
    elif legacy:
        status = "legacy"
    elif wrong:
        status = "mismatch"
    elif missing:
        status = "partial"
    else:
        status = "match"
    return dict(status=status, matched=len(REQUIRED) - len(missing) - len(wrong),
                required=len(REQUIRED), missing=missing, wrong=wrong, duplicate_classes=duplicates)


def self_test():
    def check(expected, specs, bridge=True):
        lines = []
        for owner, simple in OWNERS.items():
            lines += [f"  Class descriptor  : '{owner}'", "  Static fields     -",
                      f"    #0 : (in {owner})", "      name : 'getBinding'",
                      "      type : '()V'", "      access : 0x0001", "  Direct methods    -"]
            for (c, name), desc in specs.items():
                if c == simple:
                    lines += [f"    #0 : (in {owner})", f"      name : '{name}'",
                              f"      type : '{desc}'", "      access : 0x0012 (PRIVATE FINAL)"]
            if simple == ICON and bridge:
                lines += ["  Virtual methods -", f"    #1 : (in {owner})", "      name : 'getIconView'",
                          "      type : '()Landroid/view/View;'", "      access : 0x1041 (PUBLIC BRIDGE SYNTHETIC)"]
        if inspect_dump(lines)["status"] != expected:
            raise AssertionError(expected)
        return lines

    data = check("match", REQUIRED)
    check("match", REQUIRED, False)
    check("partial", {k: v for k, v in REQUIRED.items() if k != (CARD, "getBinding")})
    check("mismatch", {k: v for k, v in REQUIRED.items() if k != (ICON, "getIconView")})
    check("mismatch", {**REQUIRED, OLD_BG: "()V"})
    check("legacy", {OLD_ICON: f"({STATE}ZZ)V", OLD_BG: "()V"}, False)
    for flags in ("0x0008", "0x1041", "0x0400"):
        mutated = [line.replace("0x0012", flags) for line in data]
        if inspect_dump(mutated)["status"] != "mismatch":
            raise AssertionError(flags)
    if inspect_dump(data + data)["status"] != "mismatch" or inspect_dump([])["status"] != "unrecognized":
        raise AssertionError("duplicate or invalid input")
    print("PASS QS method declarations")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", nargs="?", help="Local plugin APK, or plain dexdump with --text")
    parser.add_argument("--dexdump", default="dexdump", help="Android SDK dexdump executable")
    parser.add_argument("--text", action="store_true", help="Parse dexdump output, use - for stdin")
    parser.add_argument("--self-test", action="store_true", help="Run built-in synthetic tests")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return 0
    if not args.input:
        parser.error("provide the plugin APK, a text dump, or --self-test")
    try:
        if args.text and args.input == "-":
            result = inspect_dump(sys.stdin)
        elif args.text:
            with open(args.input, encoding="utf-8", errors="replace") as lines:
                result = inspect_dump(lines)
        else:
            with subprocess.Popen([args.dexdump, str(Path(args.input).resolve())],
                                  stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                                  encoding="utf-8", errors="replace") as proc:
                result = inspect_dump(proc.stdout)
            if proc.returncode:
                raise RuntimeError()
    except (OSError, RuntimeError):
        print("Cannot read input or run dexdump.", file=sys.stderr)
        return 2
    print(json.dumps(result, ensure_ascii=True, sort_keys=True))
    return 0 if result["status"] == "match" else 2 if result["status"] == "unrecognized" else 1


if __name__ == "__main__":
    sys.exit(main())
