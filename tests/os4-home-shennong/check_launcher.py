"""Run from the source checkout with python3 tests/os4-home-shennong/check_launcher.py <com.miui.home.apk>."""
import argparse
from bisect import bisect_right
import hashlib
import lzma
import os
from pathlib import Path
import struct
import subprocess
import sys
import tempfile
import zipfile

HERE = Path(__file__).resolve().parent
CPP = HERE.parents[1] / "app/src/main/cpp"
ROOTS = [
    "AndroidAttributeUtils.convertTextAlignment",
    "_FlutterTextViewState._resolveEffectiveTextAlign",
    "AndroidAttributeUtils.convertGravity",
    "Container.build",
    "Container._paddingIncludingDecoration",
    "_encodeParagraphStyle",
    "FolderHeaderWidget._buildEditor",
    "FolderHeaderWidget._buildText",
    "FolderHeaderWidget._textStyle",
    # Independent oracle for the symbol-free capacity resolver.
    "HotseatDragHandler._isSeatsFull",
    "HotSeatsConstants2.hotseatMaxFixedCount",
    "DeviceConfig.hotSeatMaxCount",
]
DESKTOP_TITLE = ["ShortcutIconWidget._buildTextWidget", "ShortcutIconWidgetConfig.customShortcutIconConfig",
                 "GridController.titleHeight"]
ANIMATION = ["AnimatedVectorDrawable.setCurrentPlayTime", "AnimatedVectorDrawable.getTotalDuration"]
DOCK = ["HotSeatLayoutDelegate.cellLayout"]
BIG_FOLDER = [
    "BigFolderCommonStrategy.calItemSize", "FolderLayoutStrategy.calItemSize",
    "FolderIconGetxController.folderIconSize", "GridController.currentConfig",
    "RxObjectMixin.value", "FolderIconGetxController.checkOrUpdateStrategy",
    "FolderIconGetxController.isInHotseat", "BigFolderCommonStrategy._calItemSizeByWidth",
    "BigFolderCommonStrategy._calItemSizeByHeight",
]
FOLDER_GEOMETRY = [
    "WidgetPositionUtil.getCellPosition", "FolderIconGetxController.calOriginPreviewIconLoc",
    "GridController.currentConfig", "Inst|find", "WidgetPositionUtil.transformPointX",
    "RxObjectMixin.value", "SwipeController.isRtl", "Offset.translate",
]


def symbol_input(image, scratch, runtime):
    # The launcher ships a compressed mini-symbol table. Use the next function,
    # including anonymous code between symbols, exactly as SymbolIndex::SpanFrom.
    if image[:6] != b"\x7fELF\x02\x01":
        raise ValueError("Expected a little endian 64-bit ELF")
    shoff = struct.unpack_from("<Q", image, 40)[0]
    entsize, count, names = struct.unpack_from("<HHH", image, 58)
    sections = [struct.unpack_from("<IIQQQQIIQQ", image, shoff + i * entsize)
                for i in range(count)]
    strings = sections[names][4]
    by_name = {image[strings + s[0]:strings + s[0] + 32].split(b"\0", 1)[0]: s
               for s in sections}
    debug, text = by_name[b".gnu_debugdata"], by_name[b".text"]
    symbols = scratch / "symbols.elf"
    symbols.write_bytes(lzma.decompress(image[debug[4]:debug[4]+debug[5]], memlimit=128 << 20))
    output = subprocess.check_output(["readelf", "-Ws", symbols], text=True)
    runtime_roots = BIG_FOLDER + FOLDER_GEOMETRY
    names = ROOTS + ANIMATION + runtime_roots + DOCK
    addresses, roots = set(), {}
    for row in output.splitlines():
        cells = row.split()
        if len(cells) < 8 or cells[3] != "FUNC":
            continue
        va = int(cells[1], 16)
        if not text[3] <= va < text[3] + text[5]:
            continue
        addresses.add(va)
        if (cells[7] in names or cells[7] in DESKTOP_TITLE) and roots.setdefault(cells[7], va) != va:
            raise ValueError(f"Ambiguous root: {cells[7]}")
    addresses = sorted(addresses)
    rows = []
    has_animation = all(name in roots for name in ANIMATION)
    for name in ROOTS + (ANIMATION if has_animation else []):
        if name == ANIMATION[0]:
            rows.append("1")
        va = roots[name]
        span = addresses[bisect_right(addresses, va)] - va
        rows.append(f"{va} {span} {va - text[3] + text[4]}")
    if not has_animation:
        rows.append("0")
    for name in runtime_roots + DOCK:
        va = roots[name]
        span = addresses[bisect_right(addresses, va)] - va
        rows.append(f"{va} {span} {va - text[3] + text[4]}")
    # An ELF name by itself is insufficient. Feed exactly the spans admitted
    # by the real registry and independently cross-check them with readelf.
    start = len(rows) - len(DOCK) - len(runtime_roots)
    registered = subprocess.check_output([runtime, scratch / "libapp.so", *runtime_roots, *ROOTS[:9]],
                                         text=True).splitlines()
    if registered[len(runtime_roots):] != rows[:9]:
        raise ValueError("Runtime folder title index disagrees with readelf")
    registered = registered[:len(runtime_roots)]
    if rows[start:start+len(runtime_roots)] != registered:
        raise ValueError("Runtime symbol index disagrees with readelf")
    rows[start:start+len(runtime_roots)] = registered
    print(f"big_folder_runtime_roots={len(BIG_FOLDER)} folder_geometry_runtime_roots={len(FOLDER_GEOMETRY)} "
          "cache_negative_controls=passed", flush=True)
    # Standalone oracle for the inline and returned line-height variants.
    rows.append(" ".join(str(roots.get(name, 0)) for name in DESKTOP_TITLE))
    return "\n".join(rows) + "\n"


RECENT_GROUPS = ("dismiss", "close-haptic")


def missing_recent_groups(output, required):
    lines = output.splitlines()
    absent = set()
    for group in RECENT_GROUPS:
        prefix = "recents_group." + group + "="
        values = [line[len(prefix):] for line in lines if line.startswith(prefix)]
        if values == ["present"]:
            continue
        if values != ["absent"] or group in required:
            absent.add(group)
    return absent


def main(apks, required=()):
    if not apks:
        raise SystemExit(__doc__)
    with tempfile.TemporaryDirectory() as tmp:
        scratch = Path(tmp)
        so = scratch / "libapp.so"
        probe = scratch / "probe"
        dispatch = scratch / "startup_dispatch_test"
        runtime = scratch / "symbol_probe"
        tweaks = CPP / "targets/home/tweaks"
        (scratch / "android").mkdir()
        (scratch / "android/log.h").write_text("#define __android_log_print(...) ((void)0)\n")
        decoders = [tweaks / "xz" / (name + ".c") for name in
                    ("xz_crc32", "xz_crc64", "xz_dec_lzma2", "xz_dec_stream")]
        subprocess.run([os.environ.get("CC", "gcc"), "-O1", "-c", *decoders], cwd=scratch, check=True)
        compiler = [os.environ.get("CXX", "g++"), "-std=c++20", "-O1",
                    "-I", CPP, "-I", CPP / "targets/home"]
        subprocess.run([*compiler, HERE / "layout_probe.cpp", "-o", probe], check=True)
        subprocess.run([*compiler, "-I", scratch, HERE / "symbol_probe.cpp", tweaks / "symtab.cpp",
                        tweaks / "scanner.cpp", *scratch.glob("*.o"), "-o", runtime], check=True)
        subprocess.run([*compiler, "-ffunction-sections", "-fdata-sections", "-Wl,--gc-sections",
                        HERE / "startup_dispatch_test.cpp", "-o", dispatch], check=True)
        failed = False
        for apk in apks:
            with zipfile.ZipFile(apk) as archive:
                image = archive.read("lib/arm64-v8a/libapp.so")
            digest = hashlib.sha256(image).hexdigest()
            print("libapp.sha256=" + digest, flush=True)
            so.write_bytes(image)
            subprocess.run([dispatch, so, digest], check=True)
            result = subprocess.run([probe, so], text=True, input=symbol_input(image, scratch, runtime),
                                    stdout=subprocess.PIPE)
            print(result.stdout, end="", flush=True)
            matches = {k: v for row in result.stdout.splitlines() if "=" in row
                       for k, v in [row.split("=", 1)] if v in {"matched", "unresolved"}}
            gaps = {k for k, v in matches.items() if v == "unresolved"}
            missing = missing_recent_groups(result.stdout, required)
            if missing:
                print("Recent groups missing or inconsistent: " + ", ".join(sorted(missing)), flush=True)
            failed |= result.returncode != 0 or len(matches) != 32 or bool(gaps) or bool(missing)
        return int(failed)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--require-recent", action="append", choices=RECENT_GROUPS, default=[],
                        help="Require this optional recents group in every supplied APK (repeatable).")
    parser.add_argument("apk", nargs="+")
    args = parser.parse_args()
    sys.exit(main(args.apk, args.require_recent))
