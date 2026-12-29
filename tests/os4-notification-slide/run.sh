#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-or-later
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
if [[ $# -gt 0 ]]; then root=$1; fi
file="$root/library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui/other/NotificationSlideScope.java"
tmp=$(mktemp -d "$here/host.XXXXXXXX")
trap 'rm -rf -- "$tmp"' EXIT
javac --release 17 -encoding UTF-8 -d "$tmp" "$file" "$here/PendingIntent.java" "$here/NotificationSlideScopeTest.java"
java -classpath "$tmp" com.sevtinge.hyperceiler.libhook.rules.systemui.other.NotificationSlideScopeTest
