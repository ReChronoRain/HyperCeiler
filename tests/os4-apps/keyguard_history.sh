#!/usr/bin/env bash
# SPDX-License-Identifier: AGPL-3.0-or-later
# 使用 Kotlin 命令行编译器执行锁屏通知历史回归测试，无需手机。
set -euo pipefail
cd "$(dirname "$0")"
src=../../library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui/lockscreen
work=$(mktemp -d)
trap 'rm -f -- "$work/history.jar" && rmdir -- "$work"' EXIT
kotlinc "$src/KeyguardHistory.kt" KeyguardHistoryTest.kt -include-runtime -d "$work/history.jar"
java -jar "$work/history.jar"
