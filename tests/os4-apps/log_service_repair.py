# SPDX-License-Identifier: AGPL-3.0-or-later
"""用 Kotlin 编译器和模拟的命令结果核对日志修复。无需设备，不执行系统命令。"""
from pathlib import Path
from tempfile import TemporaryDirectory
import argparse
import os
import subprocess

PACKAGE = "com.sevtinge.hyperceiler.common"
SOURCE = (Path(__file__).resolve().parents[2] / "library/common/src/main/java"
          / PACKAGE.replace(".", "/") / "log/LoggerHealthChecker.kt")
STUBS = {
    "Process": "package android.os\nobject Process { fun myPid() = 1 }",
    "Log": "package android.util\nobject Log { fun d(tag: String, msg: String) = 0 }",
    "ShellUtils": """package com.sevtinge.hyperceiler.common.utils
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
}""",
    "Check": r'''import com.sevtinge.hyperceiler.common.log.LoggerHealthChecker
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
}'''
}


def run():
    parser = argparse.ArgumentParser()
    parser.add_argument("--gradle-lib", type=Path, help="可选的 Gradle lib 目录")
    args = parser.parse_args()
    with TemporaryDirectory() as tmp:
        target = Path(tmp) / "check.jar"
        inputs = [str(SOURCE)]
        for name, content in STUBS.items():
            f = Path(tmp) / (name + ".kt")
            f.write_text(content, encoding="utf-8")
            inputs.append(str(f))
        if args.gradle_lib:
            library = str(args.gradle_lib.resolve() / "*")
            compiler = ["java", "-cp", library, "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
                        "-no-stdlib", "-no-reflect", "-classpath",
                        str(next(args.gradle_lib.glob("kotlin-stdlib-[0-9]*.jar")))]
            runner = ["java", "-cp", os.pathsep.join([str(target), library]), "CheckKt"]
        else:
            compiler = ["kotlinc", "-include-runtime"]
            runner = ["java", "-jar", str(target)]
        subprocess.run([*compiler, *inputs, "-d", str(target)], check=True)
        subprocess.run(runner, check=True)


if __name__ == "__main__":
    run()
