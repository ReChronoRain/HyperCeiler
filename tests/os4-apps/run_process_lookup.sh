#!/bin/sh
# SPDX-License-Identifier: AGPL-3.0-or-later
# 需要 Python 3 和 JDK 17 或更高版本，只在临时目录运行合成数据测试。
set -eu

here=$(dirname "$0")
tmp=$(mktemp -d)
trap 'rm -f "$tmp/ProcessLookup.java" && rmdir "$tmp"' EXIT
"${PYTHON:-python3}" "$here/process_lookup.py" > "$tmp/ProcessLookup.java"
java -Dfile.encoding=UTF-8 --source 17 "$tmp/ProcessLookup.java"
