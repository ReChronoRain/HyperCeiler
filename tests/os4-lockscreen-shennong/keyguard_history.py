# SPDX-License-Identifier: AGPL-3.0-or-later
"""Check SystemUI DEX indices, then run the history filter on the JVM."""

import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile

tests = Path(__file__).resolve().parent
src = tests.parents[1] / "library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui/lockscreen"
root = "com.android.systemui.statusbar.notification."


def check_index(path):
    classes = json.loads(path.read_bytes())["classes"]

    def member(owner, kind, name, signature, static=False, mutable=False):
        matches = [m for m in classes[root + owner][kind] if m["name"] == name
                   and m.get("descriptor", m.get("type")) == signature]
        if len(matches) != 1 or bool(matches[0]["flags"] & 8) != static or (mutable and matches[0]["flags"] & 16):
            raise ValueError((owner, name, matches))

    prefix = "L" + root.replace(".", "/")
    member("policy.NotificationFilterController", "methods", "forceHideOnKeyguard",
           "(" + prefix + "collection/NotificationEntry;)Z", static=True)
    member("collection.NotificationEntry", "fields", "mSbn", prefix + "ExpandedNotification;")
    member("ExpandedNotification", "fields", "mHasShownAfterUnlock", "Z", mutable=True)
    print("PASS static history filter signatures", path.name, flush=True)


if __name__ == "__main__":
    for index in sys.argv[1:]:
        check_index(Path(index))
    with tempfile.TemporaryDirectory() as tmp:
        jar = Path(tmp) / "history.jar"
        subprocess.run([os.environ.get("KOTLINC", "kotlinc"), src / "KeyguardHistory.kt",
                        tests / "KeyguardHistoryTest.kt", "-include-runtime", "-d", jar], check=True)
        subprocess.run(["java", "-jar", jar], check=True)
