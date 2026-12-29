#!/usr/bin/env python3
"""Run actual hook callbacks against JVM fixtures. Requires JAVA_HOME and kotlinc on PATH or KOTLINC."""
# SPDX-License-Identifier: AGPL-3.0-or-later
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
SRC = HERE.parents[1] / 'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook'
KOTLIN = {
    'android.os': '''object Build { const val DEVICE = "shennong" }
class Message
object Looper {
    private val main = Thread.currentThread()
    private val queue = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>()
    fun getMainLooper() = this
    fun myLooper() = if (main === Thread.currentThread()) this else null
    fun post(callback: () -> Unit) = queue.add(callback)
    fun drain() { while (true) (queue.poll() ?: return).invoke() }
}
open class Handler(looper: Looper? = null) {
    open fun handleMessage(message: Message) {}
    fun post(callback: () -> Unit) = Looper.post(callback)
}
object BatteryManager { const val EXTRA_TEMPERATURE = "temperature" }''',
    'android.content': '''class IntentFilter(val action: String)
abstract class BroadcastReceiver {
    abstract fun onReceive(context: Context, intent: Intent)
}
class Intent(private val temperature: Int?, val action: String = ACTION_BATTERY_CHANGED) {
    companion object { const val ACTION_BATTERY_CHANGED = "android.intent.action.BATTERY_CHANGED" }
    var whileReading: (() -> Unit)? = null
    fun getIntExtra(name: String, default: Int): Int {
        check(name == "temperature")
        whileReading?.invoke()
        return temperature ?: default
    }
}
class Context(var battery: Intent? = null, var denied: Boolean = false) {
    companion object { const val RECEIVER_NOT_EXPORTED = 4 }
    val applicationContext: Context? get() = this
    val receivers = mutableSetOf<BroadcastReceiver>()
    var registrations = 0
    var removals = 0
    fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter): Intent? {
        check(receiver == null && filter.action == Intent.ACTION_BATTERY_CHANGED)
        if (denied) throw SecurityException()
        return battery
    }
    fun registerReceiver(receiver: BroadcastReceiver, filter: IntentFilter, flags: Int): Intent? {
        check(flags == RECEIVER_NOT_EXPORTED && filter.action == Intent.ACTION_BATTERY_CHANGED)
        if (denied) throw SecurityException()
        check(receivers.add(receiver))
        registrations++
        return battery
    }
    fun unregisterReceiver(receiver: BroadcastReceiver) {
        removals++
        if (!receivers.remove(receiver)) throw IllegalArgumentException()
    }
}''',
    'com.miui.powercenter': '''import android.content.Context
object BatteryFragment {
    @JvmStatic private fun N0(c: Context) = "normal"
    @JvmStatic private fun other(c: Context) = "unknown"
    @JvmStatic @JvmSynthetic private fun J0(c: Context) = N0(c)
    @JvmStatic private fun wrong(c: String) = c
    @JvmStatic private fun number(c: Context) = 0
    @JvmStatic fun visible(c: Context) = "public"
    private fun member(c: Context) = "instance"
}
object OtherFragment { @JvmStatic private fun N0(c: Context) = "not a label" }''',
    'com.miui.powercenter.nightcharge': '''import android.content.Context
object ChargeProtectFragment { @JvmStatic private fun renamed(c: Context) = "normal" }''',
    'android.annotation': 'annotation class SuppressLint(vararg val value: String)',
    'android.view': '''class Resources {
    var id = 1
    fun getIdentifier(name: String, type: String, pkg: String): Int {
        check(name == "current_temperature_state" && type == "id" && pkg == "com.miui.securitycenter")
        return id
    }
}
open class View {
    interface OnAttachStateChangeListener {
        fun onViewAttachedToWindow(view: View)
        fun onViewDetachedFromWindow(view: View)
    }
    val context = android.content.Context()
    val resources = Resources()
    var child: View? = null
    var isAttachedToWindow = false
    val listeners = mutableListOf<OnAttachStateChangeListener>()
    fun post(callback: () -> Unit) = android.os.Looper.post(callback)
    fun addOnAttachStateChangeListener(item: OnAttachStateChangeListener) { listeners.add(item) }
    fun removeOnAttachStateChangeListener(item: OnAttachStateChangeListener) { listeners.remove(item) }
    fun attach() { isAttachedToWindow = true; listeners.toList().forEach { it.onViewAttachedToWindow(this) } }
    fun detach() { isAttachedToWindow = false; listeners.toList().forEach { it.onViewDetachedFromWindow(this) } }
    @Suppress("UNCHECKED_CAST") fun <T: View> findViewById(id: Int): T? = if (id == 1) child as? T else null
}''',
    'android.widget': '''class TextView : android.view.View() {
    var writes = 0
    var text: CharSequence = ""
        set(value) { field = value; writes++ }
    var selected = false
    var isSingleLine = false
    fun setTextIsSelectable(value: Boolean) { selected = value }
}''',
    'com.sevtinge.hyperceiler.common.log':
        'object XposedLog { fun w(tag: String, msg: String, error: Throwable) {} }',
    'com.sevtinge.hyperceiler.common.utils': '''object PrefsBridge {
    var selectable = false
    var singleLine = false
    var model = ""
    fun getBoolean(key: String) = when (key) {
        "file_explorer_can_selectable" -> selectable
        "file_explorer_is_single_line" -> singleLine
        else -> error(key)
    }
    fun getString(key: String, default: String): String {
        check(key == "screenshot_device_customize")
        return model
    }
}''',
    'com.sevtinge.hyperceiler.libhook.base': '''abstract class BaseHook {
    val TAG = "test"
    abstract fun init()
    fun findClassIfExists(name: String) = owners[name]
    fun findClass(name: String) = owners.getValue(name)
    companion object { val owners = mutableMapOf<String, Class<*>>() }
}''',
    'com.sevtinge.hyperceiler.libhook.utils.api': '''object DeviceHelper {
    object System { fun isMoreHyperOSVersion(code: Float) = code <= 4f }
}''',
    'io.github.lingqiqi5211.ezhooktool.core.java': '''object Fields {
    fun setStaticObjectField(owner: Class<*>, field: String, value: String): Unit = error("global mutation")
}''',
    'io.github.lingqiqi5211.ezhooktool.xposed.dsl': '''import java.lang.reflect.Method

class Param(val thisObject: Any?, var result: Any? = null, val hasThrowable: Boolean = false,
    val isSkipped: Boolean = false)
val afterHooks = mutableMapOf<Method, (Param) -> Unit>()
fun Method.createAfterHook(callback: (Param) -> Unit) { afterHooks[this] = callback }
class Hook {
    fun before(callback: (Param) -> Unit) {}
    fun after(callback: (Param) -> Unit) {}
}
fun Method.createHook(block: Hook.() -> Unit): Unit = error("legacy hook on OS4")'''
}

JAVA = {
    'com.sevtinge.hyperceiler.libhook.BuildConfig': 'public static final boolean DEBUG = false;',
    'android.util.Log': 'public static int d(String tag, String event) { return 0; }',
    'android.os.Bundle': '''private final java.util.Map<String, String> data = new java.util.HashMap<>();
        public Bundle() {}
        public Bundle(Bundle source) { data.putAll(source.data); }
        public void putString(String key, String value) { data.put(key, value); }
        public String getString(String key) { return data.get(key); }''',
    'android.content.AttributionSource': '''public int uid = 10123;
        public String name = "com.miui.weather2";
        public int getUid() { return uid; }
        public String getPackageName() { return name; }''',
    'android.content.pm.PackageManager': 'public static class NameNotFoundException extends Exception {}',
    'android.content.pm.PackageInfo': '''public static long version = 180001050L;
        public static int uid = 10123;
        public PackageInfo applicationInfo = this;
        public long getLongVersionCode() { return version; }''',
    'com.sevtinge.hyperceiler.common.utils.PrefsBridge': '''
        public static java.util.Map<String, Object> prefs = new java.util.HashMap<>();
        public static java.util.Map<String, ?> getAll() { return prefs; }''',
    'android.os.PowerManager': 'public boolean isInteractive() { return true; }',
    'android.os.SystemClock': '''public static volatile long now = 2000000000L;
        public static long elapsedRealtimeNanos() { return now; }''',
    'android.os.Binder': '''public static int getCallingUid() { return 10123; }
        public static int pid = 81;
        public static int getCallingPid() { return pid; }''',
    'android.os.IBinder': 'public static final int FLAG_ONEWAY = 1;',
    'android.os.Parcel': '''public void enforceInterface(String name) {}
        public int dataAvail() { return 0; }
        public void setDataSize(int n) {}
        public void setDataPosition(int n) {}
        public void writeInt(int n) {}
        public void writeLong(long n) {}''',
    'android.net.Uri': '''private String value;
        public static Uri parse(String s) { Uri u = new Uri(); u.value = s; return u; }
        public String toString() { return value; }''',
    'android.content.Context': '''public static int enabled=1,lookups=0;
        public static Runnable duringPackage;
        public static class AppInfo { public boolean enabled; }
        public AppInfo getApplicationInfo(String name,int flags)
            throws android.content.pm.PackageManager.NameNotFoundException {
            lookups++;
            if (duringPackage!=null) duringPackage.run();
            if (enabled==-1) throw new IllegalStateException("unavailable");
            if (enabled==-2) throw new android.content.pm.PackageManager.NameNotFoundException();
            var info=new AppInfo();
            info.enabled=enabled==1;
            return info;
        }
        public <T> T getSystemService(Class<T> type) { return null; }
        public Context getPackageManager() { return this; }
        public android.content.pm.PackageInfo getPackageInfo(String name, int flags)
            throws android.content.pm.PackageManager.NameNotFoundException {
            return new android.content.pm.PackageInfo();
        }
        public String[] getPackagesForUid(int id) { return null; }
        public ContentResolver getContentResolver() { return new ContentResolver(); }''',
    'android.content.SharedPreferences': 'public java.util.Map<String, ?> getAll() { return null; }',
    'android.content.ContentResolver': '''public static Runnable duringQuery, duringRegister;
        public static int registers, failures, unregisters;
        public static int queries;
        public static int level = 2;
        public static boolean allow = true;
        public static final java.util.Map<String, Object> weather = new java.util.HashMap<>();
        public static android.database.ContentObserver observer;
        public void registerContentObserver(android.net.Uri uri, boolean subtree, android.database.ContentObserver o) {
            if (++registers <= failures) throw new IllegalStateException("registration unavailable");
            observer = o;
            if (duringRegister != null) duringRegister.run();
        }
        public void unregisterContentObserver(android.database.ContentObserver o) { unregisters++; if (observer == o) observer = null; }
        public android.database.Cursor query(android.net.Uri uri, Object a, Object b, Object c, Object d) {
            queries++;
            var prefs = new SharedPreferences() {
                public java.util.Map<String, ?> getAll() {
                    var values = new java.util.HashMap<String, Object>();
                    values.put("prefs_key_weather_device_level", String.valueOf(level));
                    values.put("prefs_key_allow_hook", allow);
                    values.putAll(weather);
                    return values;
                }
            };
            var cursor = com.sevtinge.hyperceiler.libhook.provider.WeatherPrefsSnapshot.cursor(prefs);
            if (duringQuery != null) duringQuery.run();
            return cursor;
        }''',
    'android.database.ContentObserver': '''public ContentObserver(Object handler) {}
        public void onChange(boolean self, android.net.Uri uri) {}''',
    'android.database.Cursor implements AutoCloseable': '''public static final int FIELD_TYPE_INTEGER = 1, FIELD_TYPE_STRING = 3;
        String[] names;
        java.util.ArrayList<Object> row = new java.util.ArrayList<>();
        public int getCount() { return 1; }
        public int getColumnCount() { return names.length; }
        public boolean moveToFirst() { return true; }
        public String getColumnName(int i) { return names[i]; }
        public boolean isNull(int i) { return row.get(i) == null; }
        public int getType(int i) { return row.get(i) instanceof String ? 3 : 1; }
        public int getInt(int i) { return ((Number) row.get(i)).intValue(); }
        public long getLong(int i) { return ((Number) row.get(i)).longValue(); }
        public String getString(int i) { return (String) row.get(i); }
        public void close() {}''',
    'android.database.MatrixCursor extends Cursor': '''public MatrixCursor(String[] columns) { names = columns; }
        public RowBuilder newRow() { return new RowBuilder(); }
        public class RowBuilder { public RowBuilder add(Object value) { row.add(value); return this; } }''',
    'com.sevtinge.hyperceiler.libhook.base.BaseLoad': '''public static BaseLoad getXposed() { return null; }
        public String getFrameworkName() { return null; }
        public String getFrameworkVersion() { return null; }
        public long getFrameworkVersionCode() { return 0; }''',
    'com.sevtinge.hyperceiler.libhook.utils.api.ContextUtils': '''public static final int FlAG_ONLY_ANDROID = 1;
        public static android.content.Context getContextNoError(int n) { return new android.content.Context(); }'''
}


def run(*args):
    subprocess.run([str(arg) for arg in args], check=True, timeout=100)


def main():
    compiler = os.environ.get('KOTLINC') or shutil.which('kotlinc')
    if not compiler:
        raise SystemExit('Set KOTLINC to your kotlinc executable')
    jdk = Path(os.environ['JAVA_HOME']) / 'bin'
    with tempfile.TemporaryDirectory() as work:
        tmp = Path(work)
        for i, (package, source) in enumerate(KOTLIN.items()):
            (tmp / f'Adapter{i}.kt').write_text(f'package {package}\n{source}\n', encoding='utf-8')
        run(compiler, *tmp.glob('*.kt'), HERE / 'AppHooksTest.kt', HERE / 'BatteryTemperatureTest.kt',
            HERE / 'MoreBatteryInfoTest.kt', HERE / 'ChargeTemperatureUpdatesTest.kt',
            HERE / 'BatteryTemperatureRowsTest.kt', SRC / 'rules/securitycenter/battery/BatteryTemperatureRows.kt',
            HERE / 'PowerRankDurationTest.kt', SRC / 'rules/securitycenter/battery/PowerRankDuration.kt',
            SRC / 'rules/securitycenter/battery/BatteryTemperature.kt',
            SRC / 'rules/securitycenter/battery/ChargeInfoRefresh.kt',
            SRC / 'rules/securitycenter/battery/ChargeTemperatureUpdates.kt',
            SRC / 'rules/fileexplorer/SelectName.kt', SRC / 'rules/screenshot/DeviceShellCustomize.kt',
            '-include-runtime', '-d', tmp / 'hooks.jar')
        run(jdk / 'java', '-jar', tmp / 'hooks.jar')
        for name, body in JAVA.items():
            package, decl = name.rsplit('.', 1)
            path = tmp / (decl.split()[0] + '.java')
            path.write_text(f'package {package};\npublic class {decl} {{\n    {body}\n}}\n', encoding='utf-8')
        run(jdk / 'javac', '--release', '21', '-encoding', 'UTF-8', '-d', tmp, *tmp.glob('*.java'),
            HERE / 'WeatherTest.java', SRC / 'rules/weather/WeatherDisplayLevelOS4.java',
            SRC / 'base/FrameworkHookGate.java', SRC / 'provider/WeatherPrefsSnapshot.java',
            SRC / 'rules/weather/WeatherNativeEndpointOS4.java', SRC / 'rules/weather/WeatherPrefObserverOS4.java')
        run(jdk / 'java', '-cp', tmp, 'com.sevtinge.hyperceiler.libhook.rules.weather.WeatherTest')
        (tmp / 'Log.java').write_text('''package android.util;
public class Log {
    public static final java.util.List<String> lines = new java.util.concurrent.CopyOnWriteArrayList<>();
    public static boolean fail;
    public static int i(String tag, String line) {
        if (fail) throw new IllegalStateException("no logging");
        lines.add(tag + "/" + line);
        return 0;
    }
}''', encoding='utf-8')
        for debug in ('false', 'true'):
            (tmp / 'BuildConfig.java').write_text(
                'package com.sevtinge.hyperceiler.libhook; public class BuildConfig {'
                f'public static final boolean DEBUG = {debug};}}', encoding='utf-8')
            run(jdk / 'javac', '--release', '21', '-d', tmp, tmp / 'Log.java',
                tmp / 'BuildConfig.java', HERE / 'LauncherStartupTraceTest.java',
                SRC / 'rules/home/other/LauncherStartupTrace.java')
            run(jdk / 'java', '-cp', tmp,
                'com.sevtinge.hyperceiler.libhook.rules.home.other.LauncherStartupTraceTest')


if __name__ == '__main__':
    main()
