"""Drive the debug-only page inspector on a single paired device."""
import argparse
from pathlib import Path
import re
import subprocess

p = argparse.ArgumentParser()
p.add_argument("--adb", default="adb")
p.add_argument("--serial", required=True)
p.add_argument("--pages", default="all")
p.add_argument("--out", type=Path, required=True)
args = p.parse_args()
if not re.fullmatch(r"[\w,]+", args.pages):
    p.error("Use a comma-separated page list, index or all")
adb = [args.adb, "-s", args.serial, "shell"]
def shell(*cmd):
    return subprocess.check_output(adb+list(cmd), encoding="utf8", errors="replace", timeout=25)

package = "com.sevtinge.hyperceiler"
app = shell("dumpsys package "+package+" | grep 'versionName='")
version = app.strip().splitlines()[0].strip()
device = [shell("getprop", prop).strip() for prop in
          ("ro.product.device", "ro.build.version.incremental", "ro.build.version.sdk")]
args.out.parent.mkdir(exist_ok=True, parents=True)
failed = True
with args.out.open("w", encoding="utf8") as file, subprocess.Popen(
    adb+["am", "instrument", "-w", "-r", "-e", "pages", args.pages,
         "org.hyperceiler.tests.pages/.Pages"], stdout=subprocess.PIPE, encoding="utf8", errors="replace") as check:
    print("device", *device, version, sep="\t", file=file)
    count = 0
    for line in check.stdout:
        if line.startswith("INSTRUMENTATION_STATUS: row="):
            msg=line.strip().partition("row=")[2]
            print(msg, file=file, flush=True)
            if msg == "ready":
                shell("am", "start", "-W", "-n", package+"/.dashboard.SubSettings", "-a", "android.intent.action.MAIN")
            if msg.startswith("page\t"):
                count += 1
            if msg.split("\t")[0] in {"error","fatal","not-restored","xml-error","route"}:
                print(msg, flush=True)
        elif line.startswith("INSTRUMENTATION_CODE:"):
            failed = line.strip() != "INSTRUMENTATION_CODE: -1"
print("Mounted pages",count)
if failed or check.returncode or (args.pages != "index" and not count):
    raise SystemExit("Incomplete test run")
