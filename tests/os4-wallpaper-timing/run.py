"""Run the actual Kotlin rule with host stand-ins and optional device DEX inventory."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
RULE = (HERE.parents[1] / "library/libhook/src/main/java/com/sevtinge/hyperceiler/"
        "libhook/rules/systemui/lockscreen/LinkageAnimCustomer.kt")


def dex_test(path):
    classes = json.loads(path.read_text(encoding="utf-8"))["classes"]
    panel = "com.android.keyguard.panel.KeyguardPanelViewController"
    wallpaper = classes[panel + "$doWallpaperBlackAnim$1"]
    transition = "Lmiuix/animation/listener/TransitionListener;"
    if wallpaper["super"] != transition:
        raise ValueError("Listener type drift")
    fields = {f["name"]: f["type"] for f in wallpaper["fields"]}
    for name, desc in [("$show", "Z"), ("$targetWallpaperBlack", "F"),
                       ("this$0", "L" + panel.replace(".", "/") + ";")]:
        if fields.get(name) != desc:
            raise ValueError((name, fields.get(name)))
    style = "miuix.animation.utils.EaseManager$InterpolateEaseStyle"
    config = "miuix.animation.base.AnimConfig"
    for owner, method, desc in [
        (panel, "doWallpaperBlackAnim", "(ZFIZLcom/android/keyguard/clock/animation/AnimationTracker;)V"),
        (style, "<init>", "(I[F)V"),
        (style, "setDuration", "(J)Lmiuix/animation/utils/EaseManager$InterpolateEaseStyle;"),
        (config, "addListeners", "([" + transition + ")Lmiuix/animation/base/AnimConfig;"),
        (config, "setEase", "(Lmiuix/animation/utils/EaseManager$EaseStyle;)Lmiuix/animation/base/AnimConfig;")
    ]:
        if not any(m["name"] == method and m["descriptor"] == desc and m["flags"] & 9 == 1
                   for m in classes[owner]["methods"]):
            raise ValueError((owner, method, desc))
    print("PASS: wallpaper listener, three fields and five method signatures in SystemUI DEX index")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--kotlin-home", type=Path, default=os.getenv("KOTLIN_HOME"))
    parser.add_argument("--dex-index", type=Path)
    args = parser.parse_args()
    if not args.kotlin_home:
        parser.error("set KOTLIN_HOME or pass --kotlin-home")
    if args.dex_index:
        dex_test(args.dex_index)
    with tempfile.TemporaryDirectory() as path:
        tmp = Path(path)
        fixtures = (HERE / "fixtures.txt").read_text(encoding="utf-8")
        for i, body in enumerate(re.split(r"(?m)(?=^package )", fixtures)):
            if body.strip():
                (tmp / f"Fixture{i}.kt").write_text(body, encoding="utf-8")
        jar = tmp / "timing.jar"
        subprocess.run([
            "java", "-cp", args.kotlin_home / "lib/kotlin-compiler.jar",
            "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-kotlin-home", args.kotlin_home,
            "-include-runtime", "-d", jar, RULE, HERE / "TimingTest.kt", *tmp.glob("*.kt")
        ], check=True)
        subprocess.run(["java", "-jar", jar], check=True)


if __name__ == "__main__":
    main()
