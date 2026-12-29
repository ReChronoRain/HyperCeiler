#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-or-later
# 用 JDK 21 或更高版本编译真实回调，不依赖系统镜像。
set -euo pipefail
cd "$(dirname "$0")"
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
src=../../library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui/statusbar/icon/all
python3 -B wifi_icon.py "$work/src"
javac --release 21 -encoding UTF-8 -d "$work" "$work/src/"*.java "$src/WifiIconOS4.java" "$src/MiuiWifiGroups.java"
java -ea -cp "$work" com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all.WifiTest
