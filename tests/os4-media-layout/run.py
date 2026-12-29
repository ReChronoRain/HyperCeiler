"""Run with Python 3.10+, JDK 21+ and KOTLIN_HOME (or --kotlin-home)."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
from xml.etree import ElementTree

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1] / "library"
LIB = ROOT / "libhook/src/main/java/com/sevtinge/hyperceiler/libhook"
MEDIA = LIB / "rules/systemui/controlcenter/media3"


def route_test(tmp):
    source = (LIB / "app/SystemUI/SystemUIB.java").read_text(encoding="utf-8")
    route = re.search(r"initHook\(MediaViewLayout\.INSTANCE,[^;]+;", source).group()
    keys = []
    for name in ("system_ui_control_center_media_cards", "system_ui_status_bar_island_media_card"):
        xml = ElementTree.parse(ROOT / "core/src/main/res/xml" / (name + ".xml"))
        key_attr = "{http://schemas.android.com/apk/res/android}key"
        attrs = [el.get(key_attr, "") for el in xml.iter()]
        (switch,) = [key for key in attrs if key.endswith("media_button_layout_switch")]
        keys.append(switch.removeprefix("prefs_key_"))
        # Check the units as well as the keys. A padding of 40 represents the
        # unmodified 4 dp default. Radius still uses the legacy unscaled range.
        buttons = {"format": "%s px", "defaultValue": "140", "minValue": "50", "maxValue": "200"}
        controls = {
            "media_button": buttons,
            "media_button_custom": buttons,
            "title_padding": {"format": "%.1f dp", "defaultValue": "40", "dividerValue": "10", "maxValue": "360"},
            "progress_corner_radius": {"format": "%s", "defaultValue": "36", "minValue": "12", "maxValue": "90"},
        }
        attr = "{http://schemas.android.com/apk/res-auto}"
        for suffix, spec in controls.items():
            key = switch.removesuffix("media_button_layout_switch") + suffix
            (slider,) = [el for el in xml.iter() if el.get(key_attr) == key]
            expected = {**spec, "stepValue": "1", "defaultValueTitle": "@string/array_default"}
            for field, value in expected.items():
                if slider.get(attr + field) != value:
                    raise ValueError((key, field, slider.get(attr + field)))
    java = tmp / "Route.java"
    java.write_text("""
class Route {
    static class PrefsBridge {
        static int mask;
        static boolean getBoolean(String key) {
            if (key.equals("%s")) return (mask & 1) != 0;
            if (key.equals("%s")) return (mask & 2) != 0;
            throw new AssertionError(key);
        }
    }
    enum MediaViewLayout { INSTANCE }
    static void initHook(Object rule, boolean enabled) {
        if (enabled != (PrefsBridge.mask != 0)) throw new AssertionError(PrefsBridge.mask);
    }
    public static void main(String[] args) {
        for (PrefsBridge.mask = 0; PrefsBridge.mask < 4; PrefsBridge.mask++) {
            %s
        }
        System.out.println("PASS: both XML switches, all four route combinations");
    }
}
""" % (*keys, route), encoding="utf-8")
    subprocess.run(["java", java], check=True)


def dex_test(index):
    data = json.loads(index.read_text(encoding="utf-8"))
    c = data["classes"]
    base = "com.android.systemui.statusbar.notification."
    nc = base + "mediacontrol."
    di = base + "mediaisland."
    button = "Landroid/widget/ImageButton;"
    shared = "Lcom/android/systemui/media/controls/shared/model/"
    action = shared + "MediaAction;"
    media = shared + "MediaData;"
    animation = "Lcom/android/systemui/media/controls/ui/animation/AnimationBindHandler;"
    holder = "L" + di.replace(".", "/") + "MiuiIslandMediaViewHolder;"
    methods = [
        (nc + "MiuiMediaNotificationControllerImpl", r"updateLayout(?:\$\d+)?", ""),
        (nc + "MiuiMediaNotificationControllerImpl", "loadLayout", ""),
        (di + "MiuiIslandMediaControllerImpl", "resetPlayerHolder", ""),
        (nc + "MiuiMediaViewControllerImpl", "bindButtonCommon", button + action),
        (di + "MiuiIslandMediaViewBinderImpl", "bindButtonCommon", button + action + animation),
        (nc + "MiuiMediaActionButtonUtils", "bindButtonsCommon", button + action + animation),
        (nc + "MiuiMediaViewControllerImpl", "setSeamless", media),
        (di + "MiuiIslandMediaViewBinderImpl", "setSeamless", media + holder),
    ]
    for owner, name, args in methods:
        matches = [m for m in c[owner]["methods"] if re.fullmatch(name, m["name"])
                   and m["descriptor"] == "(" + args + ")V" and not m["flags"] & 8]
        if len(matches) != 1:
            raise ValueError((owner, name, matches))
    fields = {f["name"]: f["type"] for f in c[nc + "MiuiMediaActionButtonUtils"]["fields"]}
    for name, expected in [("play", button), ("prev", button), ("next", button), ("island", "Z")]:
        if fields.get(name) != expected:
            raise ValueError((name, fields.get(name)))
    print("PASS: 8 methods and 4 fields in SystemUI DEX index", data.get("sha256"))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--kotlin-home", type=Path, default=os.getenv("KOTLIN_HOME"))
    parser.add_argument("--dex-index", type=Path, help="Optional JSON index of SystemUI classes")
    args = parser.parse_args()
    if not args.kotlin_home:
        parser.error("set KOTLIN_HOME or pass --kotlin-home")
    if args.dex_index:
        dex_test(args.dex_index)
    with tempfile.TemporaryDirectory() as path:
        tmp = Path(path)
        route_test(tmp)
        fixtures = (HERE / "fixtures.txt").read_text(encoding="utf-8")
        for i, body in enumerate(re.split(r"(?m)(?=^package )", fixtures)):
            if body.strip():
                (tmp / f"Fixture{i}.kt").write_text(body, encoding="utf-8")
        jar = tmp / "checks.jar"
        subprocess.run([
            "java", "-cp", args.kotlin_home / "lib/kotlin-compiler.jar",
            "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-kotlin-home", args.kotlin_home,
            "-include-runtime", "-d", jar, MEDIA / "MediaLayoutTargetsOS4.kt",
            MEDIA / "MediaButtonSizeOS4.kt", HERE / "MediaLayoutTest.kt", *tmp.glob("*.kt")
        ], check=True)
        subprocess.run(["java", "-jar", jar], check=True)


if __name__ == "__main__":
    main()
