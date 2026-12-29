"""Compare only declared Xposed scopes. Version names never prove functional compatibility."""
import argparse
import csv
import hashlib
import json
import re
import subprocess
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SCOPE = ROOT / "library/libhook/src/main/resources/META-INF/xposed/scope.list"
PACKAGES = [p.strip() for p in SCOPE.read_text(encoding="utf8").splitlines() if p.strip()]
if not all(re.fullmatch(r"[A-Za-z_][A-Za-z_0-9.]*", p) for p in PACKAGES):
    raise ValueError("Unexpected package in scope list")


def collect(adb, serial):
    def shell(*args):
        return subprocess.check_output([adb, "-s", serial, "shell", *args], timeout=90,
                                       encoding="utf8", errors="replace").strip()
    props = {k: shell("getprop", k) for k in ("ro.product.device", "ro.product.model",
        "ro.build.version.incremental", "ro.build.version.release", "ro.build.version.sdk")}
    # Select only the version field. No package lists or application data leave the device.
    result = {"system": props["ro.build.version.release"]}
    for start in range(0, len(PACKAGES), 12):
        names = [k for k in PACKAGES[start:start + 12] if k != "system"]
        cmd = ('for pkg in ' + " ".join(names) + '; do '
               'v=$(dumpsys package "$pkg" | sed -n "s/^ *versionName=//p" | sed -n "1p"); '
               'printf "%s\\t%s\\n" "$pkg" "$v"; done')
        for line in shell(cmd).splitlines():
            name, _, value = line.partition("\t")
            if name in names:
                result[name] = value.strip()
    if set(result) != set(PACKAGES):
        raise RuntimeError("Incomplete ADB response, try again after boot")
    return {"properties": props, "versions": result}


def firmware(path):
    values = {name: set() for name in PACKAGES}
    for item in json.loads(path.read_text(encoding="utf-8-sig")):
        name = item.get("package")
        version = item.get("versionName")
        if name in values and version:
            values[name].add(str(version))
    return {name: " | ".join(sorted(versions)) for name, versions in values.items()}


def digest(path):
    with path.open("rb") as file:
        h = hashlib.sha256()
        for block in iter(lambda: file.read(1024 * 1024), b""):
            h.update(block)
        return h.hexdigest()


def read_snapshot(path):
    data = json.loads(path.read_text(encoding="utf-8-sig"))
    if set(data["versions"]) != set(PACKAGES):
        raise ValueError("Snapshot does not match this revision's scope.list")
    for key, value in data.get("sha256", {}).items():
        if key not in PACKAGES or not re.fullmatch(r"[0-9a-f]{64}", value):
            raise ValueError("Unexpected sample hash in snapshot")
    return data


def compare(device, reference, device_hashes, reference_hashes):
    for pkg in PACKAGES:
        a, b = device.get(pkg, ""), reference.get(pkg, "")
        ha, hb = device_hashes.get(pkg, ""), reference_hashes.get(pkg, "")
        if not a or not b:
            status = "至少一方无版本记录"
        elif a != b:
            status = "版本名称不同"
        elif ha and hb:
            status = "版本名称相同，APK 不同" if ha != hb else "APK 一致"
        else:
            status = "仅版本名称相同"
        yield [pkg, a, b, status, ha, hb]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    src = parser.add_mutually_exclusive_group(required=True)
    src.add_argument("--serial", help="Explicit paired ADB transport, read-only")
    src.add_argument("--snapshot", type=Path, help="Existing device JSON, no ADB needed")
    parser.add_argument("--adb", default="adb")
    reference = parser.add_mutually_exclusive_group()
    reference.add_argument("--firmware", type=Path, help="APK manifest inventory JSON")
    reference.add_argument("--reference", type=Path, help="Another device.json from the same scope list")
    parser.add_argument("--firmware-android", help="Android release from the firmware metadata")
    parser.add_argument("--device-apks", type=Path, help="Optional folder of package.name.apk files")
    parser.add_argument("--components", type=Path, help="Optional reference component-inventory.csv")
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    if not args.firmware and (args.components or args.firmware_android):
        parser.error("--components and --firmware-android require --firmware")
    snapshot = collect(args.adb, args.serial) if args.serial else read_snapshot(args.snapshot)
    other = read_snapshot(args.reference) if args.reference else None
    ref = other["versions"] if other else (firmware(args.firmware) if args.firmware else {})
    if args.firmware_android:
        ref["system"] = args.firmware_android
    hashes = snapshot.get("sha256", {})
    ref_hashes = other.get("sha256", {}) if other else {}
    if args.device_apks:
        if not args.device_apks.is_dir():
            parser.error("--device-apks must be a directory")
        hashes = {}
        for pkg in PACKAGES:
            apk = args.device_apks / (pkg + ".apk")
            if apk.is_file():
                hashes[pkg] = digest(apk)
    if args.components:
        with args.components.open(encoding="utf-8-sig", newline="") as f:
            for row in csv.DictReader(f):
                pkg = row["package"]
                if pkg in ref and row["versionName"] == ref[pkg] and row["sha256"]:
                    ref_hashes[pkg] = row["sha256"].lower()
    snapshot["sha256"] = hashes
    args.out.mkdir(parents=True, exist_ok=True)
    (args.out / "device.json").write_text(json.dumps(snapshot, indent=2, ensure_ascii=False), encoding="utf8")
    if not args.firmware and not args.reference:
        print(snapshot["properties"], "Snapshot only")
        return
    rows = list(compare(snapshot["versions"], ref, hashes, ref_hashes))
    with (args.out / "scopes.csv").open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.writer(f)
        writer.writerow(["作用域", "设备版本", "参考版本", "版本对比（非功能验收）", "设备样本 SHA256", "参考样本 SHA256"])
        writer.writerows(rows)
    print(snapshot["properties"], dict(Counter(row[3] for row in rows)))


if __name__ == "__main__":
    main()
