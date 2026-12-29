"""Run on Linux/WSL with python3 tests/os4-home-shennong/check_gestures.py <launcher.apk> [...]"""
import hashlib
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import zipfile

HERE = Path(__file__).resolve().parent
CPP = HERE.parents[1] / "app/src/main/cpp"

if len(sys.argv) < 2:
    raise SystemExit(__doc__)
with tempfile.TemporaryDirectory() as scratch:
    probe = Path(scratch) / "gesture_probe"
    subprocess.run([os.environ.get("CXX", "g++"), "-std=c++20", "-O2",
                    "-I", CPP, "-I", CPP / "targets/home", HERE / "gesture_probe.cpp",
                    "-o", probe], check=True)
    for apk in sys.argv[1:]:
        with zipfile.ZipFile(apk) as archive:
            data = archive.read("lib/arm64-v8a/libapp_launcher.so")
        print("libapp_launcher.sha256=" + hashlib.sha256(data).hexdigest(), flush=True)
        subprocess.run([probe], input=data, check=True)
