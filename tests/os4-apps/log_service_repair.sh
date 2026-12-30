#!/bin/sh
# SPDX-License-Identifier: AGPL-3.0-or-later
# 编译原始日志检查类，用模拟返回值核对修复逻辑，不执行设备命令。
set -eu

root=$(dirname "$0")/../..
source_file="$root/library/common/src/main/java/com/sevtinge/hyperceiler/common/log/LoggerHealthChecker.kt"
work=$(mktemp -d)
trap 'rm -f "$work"/*.kt "$work/check.jar" && rmdir "$work"' EXIT

cat > "$work/Process.kt" <<'KOTLIN'
package android.os
object Process { fun myPid() = 1 }
KOTLIN

cat > "$work/Log.kt" <<'KOTLIN'
package android.util
object Log { fun d(tag: String, msg: String) = 0 }
KOTLIN

cat > "$work/ShellUtils.kt" <<'KOTLIN'
package com.sevtinge.hyperceiler.common.utils
object ShellUtils {
    data class Reply(val result: Int, val successMsg: String?)
    lateinit var reply: Reply
    var calls = 0
    fun checkRootPermission(): Int = error("测试不得发起授权请求")
    fun execRootCommand(command: String): Reply {
        calls++
        val steps = command.substringAfter("sh -c '").removeSuffix("'").split(" && ")
        val tags = listOf("persist.log.tag.LSPosed", "persist.log.tag.LSPosed-Bridge")
        check(steps == tags.map { "resetprop -n $it V" } + tags.map { "getprop $it" })
        return reply
    }
}
KOTLIN

cat > "$work/Check.kt" <<'KOTLIN'
import com.sevtinge.hyperceiler.common.log.LoggerHealthChecker
import com.sevtinge.hyperceiler.common.utils.ShellUtils

fun main() {
    val replies = listOf(null, "", "V", "V\n", "V\nD\n", "W\nV\n", "error",
                         "warning\nV\nV\n", "V\nV\nV\n", "V\nV\n", "V\nV")
    var count = 0
    for (code in listOf(-1, 0, 1, 126, 127)) {
        for (text in replies) {
            ShellUtils.reply = ShellUtils.Reply(code, text)
            val success = LoggerHealthChecker.fixLSPosedLogService() == "SUCCESS"
            check(success == (code == 0 && text in listOf("V\nV\n", "V\nV")))
            check(ShellUtils.calls == ++count)
        }
    }
    println("日志修复通过 $count 组退出码与读回组合，每次仅调用一次命令接口")
}
KOTLIN

# 支持独立 Kotlin 编译器，也可使用已有的 Gradle 发行包。
if command -v kotlinc >/dev/null 2>&1; then
    kotlinc "$source_file" "$work"/*.kt -include-runtime -d "$work/check.jar"
    java -jar "$work/check.jar"
else
    lib="${GRADLE_HOME:?请安装 kotlinc 或设置 GRADLE_HOME}/lib"
    set -- "$lib"/kotlin-stdlib-[0-9]*.jar
    if [ "$#" -ne 1 ] || [ ! -f "$1" ]; then
        echo "未找到唯一的 Kotlin 标准库" >&2
        exit 1
    fi
    java -cp "$lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
        -no-stdlib -no-reflect -classpath "$1" "$source_file" "$work"/*.kt -d "$work/check.jar"
    java -cp "$work/check.jar:$lib/*" CheckKt
fi
