# SPDX-License-Identifier: AGPL-3.0-or-later
"""在 JDK 17 及以上版本使用 KOTLIN_HOME 核对生产水印回调和解析顺序。"""
import os
from pathlib import Path
import re
import subprocess
import tempfile

RULES = (Path(__file__).resolve().parents[2] / 'library/libhook/src/main/java'
         / 'com/sevtinge/hyperceiler/libhook/rules')

HARNESS = r'''
class Call(vararg val args: Any?) {
    var result: Any? = this
}

fun camera(it: Call) {
    // 相机回调
}
fun editor(it: Call) {
    // 编辑器回调
}

// 方法名代替真实反射对象。仅记录预解析阶段的读取顺序，不进行方法搜索或注册。
class Targets(val version: Int, val available: Set<String>) {
    val reads = mutableListOf<String>()
    var cloudCheck: String? = null
    val lpparam = version
    fun getPackageVersionCode(v: Int) = v
    fun read(name: String): String? {
        reads.add(name)
        return name.takeIf { it in available }
    }
    val cloudMethod get() = read("新版")
    val cloudOld get() = read("旧版")
    val cloudDelete get() = read("清理")

    fun prepare(): Boolean {
        // 预解析
    }
}

fun main() {
    for (act in listOf(::camera, ::editor)) {
        val absent = Call()
        act(absent)
        check(absent.result === absent)
        for (key in listOf(null, 1, "", "预览limitation", "limitation_note", "LIMITATION",
            "limitation ", "unrelated", StringBuilder("limitation"), "limitation")) {
            val call = Call(key)
            act(call)
            if (key is String && key == "limitation") check(call.result == null)
            else check(call.result === call)
        }
    }

    for (v in listOf(630039999, 630040000, 660005705, 670006204)) {
        val order = if (v < 630040000) listOf("旧版", "新版") else listOf("新版", "旧版")
        for (bits in 0..7) {
            val available = listOf("旧版", "新版", "清理").filterIndexed { i, _ ->
                bits and (1 shl i) != 0
            }.toSet()
            val targets = Targets(v, available)
            check(targets.prepare())
            check(targets.cloudCheck == order.firstOrNull { it in available })
            val expected = if (order.first() in available) order.take(1) else order
            check(targets.reads == expected + "清理")
        }
    }
    println("水印回调 22 组、相机版本和可选入口组合 32 组通过。")
}
'''


def callback(text):
    begin = text.index('name("optJSONObject")')
    match = re.search(r'^( +)before \{\n(.*?)\n\1}', text[begin:], re.M | re.S)
    assert match is not None
    return match.group(2)


def main():
    camera = (RULES / 'camera/CloudWatermark.kt').read_text('utf8')
    editor = (RULES / 'mediaeditor/UnlockCustomPhotoFrames.kt').read_text('utf8')
    keys = re.findall(r'optionalMember\("([^"]+)"\)', camera)
    assert len(set(keys)) == len(keys) == 3
    assert 'requiredMember(' not in camera
    init = camera[camera.index('override fun init()'):]
    assert not re.search(r'\b(cloudMethod|cloudOld)\b', init)
    assert 'if (isCloudData && cloudA != null)' in editor

    start = camera.index('override fun initDexKit(): Boolean {')
    prepare = camera[start:].split('{\n', 1)[1].split('\n    }', 1)[0]
    body = (HARNESS.replace('// 预解析', prepare)
            .replace('// 相机回调', callback(camera))
            .replace('// 编辑器回调', callback(editor)))
    kotlin = Path(os.environ['KOTLIN_HOME'])
    with tempfile.TemporaryDirectory() as tmp:
        src = Path(tmp) / 'Check.kt'
        src.write_text(body, 'utf8')
        jar = Path(tmp) / 'test.jar'
        subprocess.run(['java', '-cp', kotlin / 'lib/kotlin-compiler.jar',
                        'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-kotlin-home', kotlin,
                        '-d', jar, src], check=True)
        subprocess.run(['java', '-cp', os.pathsep.join(
            [str(jar), str(kotlin / 'lib/kotlin-stdlib.jar')]), 'CheckKt'], check=True)


if __name__ == '__main__':
    main()
