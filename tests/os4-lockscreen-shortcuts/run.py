"""Run the actual Kotlin rule with host stand-ins."""
import argparse
import os
from pathlib import Path
import re
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
RULE = (HERE.parents[1] / "library/libhook/src/main/java/com/sevtinge/hyperceiler/"
        "libhook/rules/systemui/lockscreen/LockscreenShortcutsOS4.kt")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--kotlin-home", type=Path, default=os.getenv("KOTLIN_HOME"))
    args = parser.parse_args()
    if not args.kotlin_home:
        parser.error("set KOTLIN_HOME or pass --kotlin-home")
    with tempfile.TemporaryDirectory() as path:
        tmp = Path(path)
        fixtures = (HERE / "fixtures.txt").read_text(encoding="utf-8")
        for i, body in enumerate(re.split(r"(?m)(?=^package )", fixtures)):
            if body.strip():
                (tmp / f"Fixture{i}.kt").write_text(body, encoding="utf-8")
        jar = tmp / "shortcuts.jar"
        subprocess.run([
            "java", "-cp", args.kotlin_home / "lib/kotlin-compiler.jar",
            "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-kotlin-home", args.kotlin_home,
            "-include-runtime", "-d", jar, RULE, HERE / "ShortcutTest.kt", *tmp.glob("*.kt")
        ], check=True)
        subprocess.run(["java", "-jar", jar], check=True)


if __name__ == "__main__":
    main()
