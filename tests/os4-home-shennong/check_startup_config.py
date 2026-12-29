"""Exercise the launcher's real cache and worker functions with fake Binder and disk I/O."""
from pathlib import Path
import os
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
CPP = HERE.parents[1] / "app/src/main/cpp"
HOME = CPP / "targets/home"
source = (HOME / "home_layout_config.cpp").read_text(encoding="utf-8")


def section(start, end):
    if source.count(start) != 1:
        raise ValueError("Review production function boundary: " + start)
    offset = source.index(start)
    return source[offset:source.index(end, offset)]


# Keep both production readers, their shared mutex and all cache transitions.
# Omit the Android service bindings, Parcel decoder and filesystem adapters.
cache = section("struct ProcessConfigCache {", "\n#else")
worker = section("bool query_config(Config &result,", "\n#if defined(__ANDROID__)")
with tempfile.TemporaryDirectory() as temp:
    scratch = Path(temp)
    (scratch / "readers.inc").write_text(cache + "\n" + worker, encoding="utf-8")
    binary = scratch / "layout_cache"
    subprocess.run([os.environ.get("CXX", "g++"), "-std=c++20", "-O1", "-pthread",
                    "-I", scratch, "-I", CPP, "-I", HOME, HERE / "startup_config_test.cpp",
                    "-o", binary], check=True)
    for case in ("live", "change", "reset", "offline", "missing", "local"):
        subprocess.run([binary, case], check=True, timeout=8)
        print("PASS startup configuration", case)
