"""Host-test the actual Monet callback and PrefsBridge against a mutable read-only remote store."""
import argparse
import os
from pathlib import Path
import runpy
import subprocess
import tempfile

COMMON = 'com.sevtinge.hyperceiler.common'
JAVA = {
    'android.os.Handler': 'public class Handler { public Handler(Object looper) {} }',
    'probe.Remote': """
import android.content.SharedPreferences;
import java.util.*;
public final class Remote implements SharedPreferences {
    public static final String KEY = "prefs_key_system_ui_monet_overlay_custom_color";
    public Object current;
    public int reads;
    public Editor edit() { throw new AssertionError("write"); }
    public Map<String,?> getAll() { throw new AssertionError("unscoped read"); }
    public int getInt(String k, int fallback) {
        if (!k.equals(KEY)) throw new AssertionError(k);
        ++reads;
        return current == null ? fallback : (Integer)current;
    }
    public String getString(String k, String fallback) {
        if (!k.equals(KEY)) throw new AssertionError(k);
        return current == null ? fallback : (String)current;
    }
}""",
}
BASE = """
package com.sevtinge.hyperceiler.libhook.base
abstract class BaseHook {
    abstract fun init()
    fun findClassIfExists(name: String): Class<*>? {
        check(name == "com.android.systemui.theme.ThemeOverlayController")
        return io.github.lingqiqi5211.ezhooktool.xposed.dsl.owner
    }
}
"""
HOOK = """
package io.github.lingqiqi5211.ezhooktool.xposed.dsl
var owner: Class<*>? = Any::class.java
class Call(val args: Array<Any?>, val isSkipped: Boolean)
class Callback {
    lateinit var invoke: (Call) -> Unit
    fun before(action: (Call) -> Unit) { invoke = action }
}
var ctor: Callback? = null
var create: Callback? = null
fun Class<*>?.hookAllConstructors(block: Callback.() -> Unit) {
    check(this == owner && ctor == null)
    ctor = Callback().apply(block)
}
fun Class<*>?.hookAllMethods(name: String, block: Callback.() -> Unit) {
    check(name == "createOverlays" && this != null && this == owner && create == null)
    create = Callback().apply(block)
}
"""
TEST = """
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.common.utils.prefs.PrefsChangeObserver
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.MonetThemeOverlay
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.*
import probe.Remote

fun main() {
    val p = Remote()
    PrefsBridge.initForHook(p)
    MonetThemeOverlay().init()
    val callback = checkNotNull(create).invoke
    ctor?.invoke?.invoke(Call(arrayOf(android.content.Context()), false))
    fun assertSeed(expected: Int) {
        val one = Call(arrayOf(42), false)
        callback(one)
        check(one.args.contentEquals(arrayOf(expected)))
    }
    assertSeed(-1)
    p.current = -65536
    repeat(128) { assertSeed(-65536) }
    p.current = -16711936
    repeat(128) { assertSeed(-16711936) }
    p.current = "-16776961"
    assertSeed(-16776961)
    p.current = "invalid"
    assertSeed(-1)
    p.current = null
    assertSeed(-1)
    check(p.reads == 260)
    println("260 real PrefsBridge seed reads, observer constructions=" + PrefsChangeObserver.count)
    check(PrefsChangeObserver.count == 0 && ctor == null) { "Unexpected constructor hook or observer" }
    p.current = -123
    val legacy = Call(arrayOf(23, true, 9), false)
    callback(legacy)
    check(legacy.args.contentEquals(arrayOf<Any?>(-123, true, 9)))
    val before = p.reads
    for (other in listOf(Call(emptyArray(), false), Call(arrayOf(null), false),
        Call(arrayOf("custom"), false), Call(arrayOf(3f), false), Call(arrayOf(23), true))) {
        val original = other.args.copyOf()
        callback(other)
        check(other.args.contentEquals(original))
    }
    check(p.reads == before)
    owner = null
    create = null
    MonetThemeOverlay().init()
    check(create == null && ctor == null)
    println("PASS next rebuild, seed type, extras, skipped calls, missing owner and no observer")
}
"""


def run(root, rule, kotlin, tmp):
    # Android stand-ins shared with the existing host test of PrefsBridge.
    stubs = dict(runpy.run_path(str(root / 'tests/os4-home-shennong/check_clear_action.py'))['STUBS'])
    stubs.update(JAVA)
    stubs['android.content.Context'] = """
public class Context {
    public static final int MODE_PRIVATE = 0;
    public Object getMainLooper() { return this; }
    public Context createDeviceProtectedStorageContext() { return this; }
    public Context getContentResolver() { return this; }
    public SharedPreferences getSharedPreferences(String k, int mode) { throw new AssertionError(); }
    public void notifyChange(String key, Object observer) { throw new AssertionError(); }
}"""
    item = COMMON + '.utils.prefs.PrefsChangeObserver'
    stubs[item] = stubs[item].replace('public static class PrefToUri', """
    public static int count;
    public PrefsChangeObserver(android.content.Context c, android.os.Handler h, boolean apply,
            PrefType type, String key, Object value) { ++count; }
    public static class PrefToUri""")
    for qualified, code in stubs.items():
        pkg, name = qualified.rsplit('.', 1)
        (tmp / (name + '.java')).write_text('package ' + pkg + ';\n' + code, encoding='utf8')
    for name, body in [('Base', BASE), ('Hook', HOOK), ('Probe', TEST)]:
        (tmp / (name + '.kt')).write_text(body, encoding='utf8')
    utils = root / 'library/common/src/main/java/com/sevtinge/hyperceiler/common/utils'
    classes = tmp / 'classes'
    classes.mkdir()
    subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8', '-d', classes,
                    utils / 'PrefsBridge.java', utils / 'prefs/PrefType.java', *tmp.glob('*.java')], check=True)
    jar = tmp / 'probe.jar'
    subprocess.run(['java', '-cp', kotlin / 'lib/*', 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                    '-kotlin-home', kotlin, '-classpath', classes, '-jvm-target', '17', '-include-runtime',
                    '-d', jar, rule, *tmp.glob('*.kt')], check=True)
    subprocess.run(['java', '-cp', str(jar) + os.pathsep + str(classes), 'ProbeKt'], check=True)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument('--rule', type=Path)
    parser.add_argument('--kotlin-home', type=Path, default=os.getenv('KOTLIN_HOME'))
    opts = parser.parse_args()
    if opts.kotlin_home is None:
        parser.error('set KOTLIN_HOME or pass --kotlin-home')
    production = ('library/libhook/src/main/java/com/sevtinge/hyperceiler/'
                  'libhook/rules/systemui/other/MonetThemeOverlay.kt')
    with tempfile.TemporaryDirectory() as temp:
        run(opts.root, opts.rule or opts.root / production, opts.kotlin_home, Path(temp))
