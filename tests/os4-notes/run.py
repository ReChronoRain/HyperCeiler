#!/usr/bin/env python3
"""Run the Notes compatibility preflight on a JVM with mock hook handles."""
# SPDX-License-Identifier: AGPL-3.0-or-later
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
SOURCE = HERE.parents[1] / 'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/notes/UnlockAI.kt'
FIXTURES = {
    'com.sevtinge.hyperceiler.common.log': '''
object XposedLog {
    var warnings = 0
    fun w(tag: String, pkg: String, warning: String) { warnings++ }
}''',
    'com.sevtinge.hyperceiler.common.utils': '''
object PrefsBridge {
    var selected = 0
    fun getStringAsInt(key: String, fallback: Int) = selected
}''',
    'com.sevtinge.hyperceiler.libhook.base': '''
abstract class BaseHook {
    abstract fun init()
    val TAG = "NotesTest"
    val packageName = "com.miui.notes"
    fun findClassIfExists(name: String): Class<*>? = owners[name]
    companion object { val owners = mutableMapOf<String, Class<*>>() }
}''',
    'io.github.lingqiqi5211.ezhooktool.xposed.dsl': '''
import java.lang.reflect.Method
val installed = mutableMapOf<String, Boolean>()
var failSecond = false
class Hook(val name: String) {
    fun returnConstant(value: Boolean) { installed[name] = value }
    fun unhook() { installed.remove(name) }
}
fun Method.createHook(configure: Hook.() -> Unit): Hook {
    if (failSecond && installed.isNotEmpty()) error("second registration failed")
    return Hook(name).apply(configure)
}'''
}

compiler = os.environ.get("KOTLINC") or shutil.which("kotlinc")
if not compiler:
    raise SystemExit("Set KOTLINC or place kotlinc on PATH")
with tempfile.TemporaryDirectory() as directory:
    tmp = Path(directory)
    for index, (package, body) in enumerate(FIXTURES.items()):
        (tmp / f"Fixture{index}.kt").write_text(f"package {package}\n{body}\n", encoding="utf-8")
    subprocess.run([compiler, *tmp.glob("*.kt"), SOURCE, HERE / "NotesTest.kt", "-d", tmp / "test.jar",
                    "-include-runtime"], check=True, timeout=100)
    subprocess.run([Path(os.environ["JAVA_HOME"]) / "bin/java", "-jar", tmp / "test.jar"],
                   check=True, timeout=20)
