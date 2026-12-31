#!/usr/bin/env bash
# 使用 JDK 和 Kotlin 编译器运行自动 NFC 主机回归，也可指定包含 Kotlin 编译器的 GRADLE_HOME。
set -euo pipefail

here="$(cd -- "$(dirname -- "$0")" && pwd)"
rule="$here/../../library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/tsmclient/AutoNfc.kt"
tmp="$(mktemp -d)"
trap 'rm -f -- "$tmp"/src/*.kt "$tmp/test.jar"; rmdir -- "$tmp/src" "$tmp"' EXIT
python3 -I "$here/auto_nfc.py" "$tmp/src"
sources=("$rule" "$tmp"/src/*.kt)
jar="$tmp/test.jar"

if [[ -n "${GRADLE_HOME:-}" ]]; then
    lib="$GRADLE_HOME/lib"
    stdlib=("$lib"/kotlin-stdlib-[0-9]*.jar)
    [[ -f "${stdlib[0]}" && ${#stdlib[@]} == 1 ]]
    java -cp "$lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
        -no-stdlib -no-reflect -classpath "${stdlib[0]}" -d "$jar" "${sources[@]}"
    java -cp "$jar:${stdlib[0]}" TestKt
else
    kotlinc "${sources[@]}" -include-runtime -d "$jar"
    java -jar "$jar"
fi
