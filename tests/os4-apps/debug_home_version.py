# SPDX-License-Identifier: AGPL-3.0-or-later
"""Exercise the real settings listeners and launcher version selector without Android."""
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

ROOT = Path(__file__).resolve().parents[2]
PAGE = ROOT / 'app/src/main/java/com/sevtinge/hyperceiler/settings/development/DevelopmentDebugModeFragment.java'
HOOK = ROOT / 'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/appbase/mihome/HomeBaseHookNew.kt'


def fragment_source():
    page = PAGE.read_text(encoding='utf-8')
    start = page.index('int currentHomeValue =')
    end = page.index('private void setPreference()', start)
    return """
class Listeners {
    static class DropDownPreference {
        interface Change { boolean changed(Object pref, Object value); }
        Change change;
        void setOnPreferenceChangeListener(Change c) { change = c; }
        boolean select(String value) { return change.changed(this, value); }
        void setVisible(boolean b) { visible = b; }
        boolean visible;
        String custom;
        String getText() { return custom; }
    }
    static class DebugModeUtils {
        static final DebugModeUtils INSTANCE = new DebugModeUtils();
        int result, writes;
        void setChooseResult(String pkg, int value) {
            assert pkg.equals("com.miui.home");
            result = value;
            writes++;
        }
    }
    static final DropDownPreference mHomeVersion = new DropDownPreference(),
        mSecurityVersion = new DropDownPreference(), mCameraVersion = new DropDownPreference(),
        mEditHomeVersion = new DropDownPreference();
    Listeners getSharedPreferences() { return this; }
    String getString(String key, String fallback) { return fallback; }
    void setPreference() {}
    void init() {
    """ + page[start:page.index('if (isPad())', start)] + page[page.index('mEditHomeVersion.setVisible(', start):end] + """
    public static void main(String[] args) {
        new Listeners().init();
        var out = DebugModeUtils.INSTANCE;
        assert !mEditHomeVersion.visible && out.writes == 0;
        for (String preset : new String[]{"601050001", "450000001", "0"}) {
            mEditHomeVersion.custom = null;
            assert mHomeVersion.select(preset) && !mEditHomeVersion.visible;
            assert out.result == Integer.parseInt(preset);
            assert mHomeVersion.select("1") && mEditHomeVersion.visible;
            assert out.result == 0 : "empty editor kept the prior preset";
            assert mEditHomeVersion.select("801031234");
            assert out.result == 801031234;
            mEditHomeVersion.custom = "801031234";
            assert mHomeVersion.select(preset) && out.result == Integer.parseInt(preset);
            assert mHomeVersion.select("1") && out.result == 801031234 : "stale preset on reselection";
            int n = out.writes;
            for (String bad : new String[]{"", "0", "-1", "8.01", "2147483648", null}) {
                assert !mEditHomeVersion.select(bad);
                assert out.writes == n && out.result == 801031234;
            }
            mEditHomeVersion.custom = "2147483648";
            assert mHomeVersion.select(preset) && mHomeVersion.select("1") && out.result == 0;
        }
    }
}
"""


def hook_source():
    code = HOOK.read_text(encoding='utf-8')
    body = code[code.index('protected open fun appVersion()'):code.index('protected open fun isPadDevice()')]
    return """
open class Launcher(val debug: Boolean, val overrideCode: Int, val installed: Int) {
    val lpparam = this
    val packageName = "com.miui.home"
    val PrefsBridge = this
    val DebugModeUtils = this
    fun ensureCacheCleanupRegistered() {}
    fun getBoolean(key: String): Boolean { check(key == "development_debug_mode"); return debug }
    fun getChooseResult(pkg: String): Int { check(debug && pkg == packageName); return overrideCode }
    fun getPackageVersionCode(param: Launcher): Int {
        check(param === this && (!debug || overrideCode <= 0))
        reads++
        return installed
    }
    var reads = 0
    var cachedDebugMode: Boolean? = null
    val cachedVersionByPkg = mutableMapOf<String, Int>()
""" + body + """
    fun test() {
        val expected = if (debug && overrideCode > 0) overrideCode else installed
        repeat(2) { check(appVersion() == expected) }
        check(reads == if (debug && overrideCode > 0) 0 else 1)
    }
}
fun main() {
    for (device in listOf(801031234, 450000592, 439000023))
        for (enabled in listOf(false, true))
            for (value in listOf(0, -1, 601050001, 450000001, 900000000))
                Launcher(enabled, value, device).test()
}
"""


with TemporaryDirectory() as tmp:
    d = Path(tmp)
    (d / 'Listeners.java').write_text(fragment_source(), encoding='utf-8')
    (d / 'Launcher.kt').write_text(hook_source(), encoding='utf-8')
    subprocess.run(['javac', '-encoding', 'UTF-8', 'Listeners.java'], cwd=d, check=True)
    subprocess.run(['java', '-ea', '-cp', '.', 'Listeners'], cwd=d, check=True)
    subprocess.run(['kotlinc', 'Launcher.kt', '-include-runtime', '-d', 'launcher.jar'], cwd=d, check=True)
    subprocess.run(['java', '-jar', 'launcher.jar'], cwd=d, check=True)
print('PASS debug version: 3 preset/custom cycles, invalid edits and 30 launcher/cache combinations')
