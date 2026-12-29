"""Exercise the OS4 recents dropdown callback and production PrefsBridge, without Android."""
from pathlib import Path
import subprocess
import tempfile
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = "com.sevtinge.hyperceiler"
COMMON = PACKAGE + ".common"
ANDROID = "{http://schemas.android.com/apk/res/android}"
APP = "{http://schemas.android.com/apk/res-auto}"

STUBS = {
    "androidx.annotation.Nullable": "public @interface Nullable {}",
    "androidx.annotation.NonNull": "public @interface NonNull {}",
    "android.text.TextUtils": """
public class TextUtils {
    public static boolean isEmpty(CharSequence s) { return s == null || s.length() == 0; }
}""",
    "android.content.SharedPreferences": """
import java.util.*;
public interface SharedPreferences {
    Map<String, ?> getAll();
    Editor edit();
    default boolean getBoolean(String k, boolean v) { throw new AssertionError(); }
    default String getString(String k, String v) { throw new AssertionError(); }
    default int getInt(String k, int v) { throw new AssertionError(); }
    default float getFloat(String k, float v) { throw new AssertionError(); }
    default long getLong(String k, long v) { throw new AssertionError(); }
    default Set<String> getStringSet(String k, Set<String> v) { throw new AssertionError(); }
    interface Editor {
        Editor putBoolean(String k, boolean b);
        boolean commit();
        default Editor remove(String k) { throw new AssertionError(); }
        default Editor clear() { throw new AssertionError(); }
        default Editor putString(String k, String s) { throw new AssertionError(); }
        default Editor putStringSet(String k, Set<String> s) { throw new AssertionError(); }
        default Editor putInt(String k, int n) { throw new AssertionError(); }
        default Editor putFloat(String k, float n) { throw new AssertionError(); }
        default Editor putLong(String k, long n) { throw new AssertionError(); }
    }
}""",
    "android.content.Context": """
public abstract class Context {
    public static final int MODE_PRIVATE = 0;
    public Context createDeviceProtectedStorageContext() { return this; }
    public Context getContentResolver() { return this; }
    public abstract SharedPreferences getSharedPreferences(String k, int mode);
    public abstract void notifyChange(String uri, Object observer);
}""",
    COMMON + ".log.AndroidLog": """
public class AndroidLog {
    public static void w(String tag, String message, Throwable... errors) {}
}""",
    COMMON + ".utils.prefs.PrefsChangeObserver": """
public class PrefsChangeObserver {
    public static class PrefToUri {
        public static String prefToUri(PrefType t, String k) { return "one/" + t + "/" + k; }
        public static String anyPrefToUri(PrefType t, String k) { return "any/" + t + "/" + k; }
    }
}""",
}

TEST = """
import java.util.*;
import android.content.*;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;

public class ClearActionTest extends Context {
    static class Store implements SharedPreferences {
        final Map<String, Object> data = new HashMap<>();
        final List<Integer> snapshots = new ArrayList<>();
        int commits, failAt;
        boolean readOnly;
        public Map<String, ?> getAll() { return Map.copyOf(data); }
        int mode() {
            return (Boolean.TRUE.equals(data.get(HIDE_CLEAR)) ? 1 : 0)
                 + (Boolean.TRUE.equals(data.get(DISABLE_CLEAR)) ? 2 : 0);
        }
        public Editor edit() {
            if (readOnly) throw new UnsupportedOperationException();
            return new Editor() {
                final Map<String, Object> staged = new HashMap<>();
                public Editor putBoolean(String k, boolean b) { staged.put(k, b); return this; }
                public boolean commit() {
                    if (++commits == failAt) return false;
                    data.putAll(staged);
                    snapshots.add(mode());
                    return true;
                }
            };
        }
    }
    final Store local = new Store(), remote = new Store();
    final List<String> uris = new ArrayList<>();
    final List<Integer> observed = new ArrayList<>();
    public SharedPreferences getSharedPreferences(String k, int mode) { return local; }
    public void notifyChange(String uri, Object observer) {
        uris.add(uri);
        observed.add(local.mode());
    }

    interface Change { boolean accept(Object sender, Object value); }
    static class DropDownPreference {
        Change listener;
        String value;
        boolean visible;
        void setVisible(boolean v) { visible = v; }
        void setValue(String v) { value = v; }
        void setOnPreferenceChangeListener(Change cb) { listener = cb; }
    }
    final DropDownPreference action = new DropDownPreference();
    final DropDownPreference mHideCleanIcon = new DropDownPreference();
    final DropDownPreference mNotHideCleanIcon = new DropDownPreference();
    DropDownPreference findPreference(String key) {
        assert key.equals("prefs_key_home_recent_clear_action_os4");
        return action;
    }
    // UI_CALLBACK

    ClearActionTest(int start) {
        local.data.put("unrelated", 9);
        if (start >= 0) {
            local.data.put(HIDE_CLEAR, (start & 1) != 0);
            local.data.put(DISABLE_CLEAR, (start & 2) != 0);
        }
        remote.data.putAll(local.data);
        PrefsBridge.initForApp(this);
        PrefsBridge.setRemotePrefs(remote);
        initClearActionForOS4();
        assert action.visible && !mHideCleanIcon.visible && !mNotHideCleanIcon.visible;
        assert Integer.parseInt(action.value) == (start < 0 ? 0 : start == 3 ? 2 : start);
        assert uris.isEmpty() && local.commits == 0 && remote.commits == 0;
    }
    boolean choose(Object value) { return action.listener.accept(action, value); }

    void verify(int end) {
        String first = end == 1 ? DISABLE_CLEAR : HIDE_CLEAR;
        String second = end == 1 ? HIDE_CLEAR : DISABLE_CLEAR;
        assert uris.equals(List.of("one/Boolean/" + first, "any/Boolean/" + first,
                                  "one/Boolean/" + second, "any/Boolean/" + second));
        assert observed.equals(Collections.nCopies(4, end)) : observed;
        assert local.commits == 1 && local.snapshots.equals(List.of(end)) : local.snapshots;
        assert local.data.equals(Map.of("unrelated", 9, HIDE_CLEAR, end == 1, DISABLE_CLEAR, end == 2));
    }

    public static void main(String[] args) {
        assert HIDE_CLEAR.equals("prefs_key_home_layout_recents_hide_clear");
        assert DISABLE_CLEAR.equals("prefs_key_home_layout_recents_no_clear");
        for (int start : new int[]{-1, 0, 1, 2, 3}) {
            for (int end = 0; end <= 2; end++) {
                var t = new ClearActionTest(start);
                assert t.choose(String.valueOf(end));
                t.verify(end);
                assert t.remote.commits == 1 && t.remote.snapshots.equals(List.of(end));
                assert t.local.data.equals(t.remote.data);
            }
        }
        var rejected = new ClearActionTest(1);
        for (Object bad : new Object[]{null, 0, true, "", "3", "01"}) assert !rejected.choose(bad);
        assert !PrefsBridge.putExclusiveBooleansByApp(HIDE_CLEAR, "home_layout_recents_hide_clear", true);
        assert !PrefsBridge.putExclusiveBooleansByApp(null, DISABLE_CLEAR, false);
        assert !PrefsBridge.putExclusiveBooleansByApp(HIDE_CLEAR, "", true);
        assert rejected.local.commits == 0 && rejected.remote.commits == 0 && rejected.uris.isEmpty();

        for (boolean readOnly : new boolean[]{false, true}) {
            var t = new ClearActionTest(1);
            t.local.readOnly = readOnly;
            t.local.failAt = 1;
            assert !t.choose("2");
            assert t.local.mode() == 1 && t.remote.commits == 0 && t.uris.isEmpty();

            var r = new ClearActionTest(2);
            r.remote.readOnly = readOnly;
            r.remote.failAt = 1;
            assert r.choose("1");
            r.verify(1);
            assert r.remote.mode() == 2;
            r.remote.readOnly = false;
            r.remote.failAt = 0;
            PrefsBridge.setRemotePrefs(r.remote);
            assert r.remote.data.equals(r.local.data);
        }
        var offline = new ClearActionTest(2);
        PrefsBridge.setRemotePrefs(null);
        assert offline.choose("1");
        offline.verify(1);
        assert offline.remote.commits == 0;
        PrefsBridge.setRemotePrefs(offline.remote);
        assert offline.remote.data.equals(offline.local.data);

        var hook = new ClearActionTest(1);
        PrefsBridge.initForHook(hook.remote);
        assert !hook.choose("2");
        assert hook.local.commits == 0 && hook.remote.commits == 0 && hook.uris.isEmpty();
        System.out.println("PASS 15 clear-mode transitions, notifications, invalid choices, "
            + "local failure, remote failure, rebind, hook write rejection");
    }
}
"""


def prepare(root, temp, test=TEST):
    core = root / "library/core/src/main"
    utils = root / "library/common/src/main/java/com/sevtinge/hyperceiler/common/utils"
    xml = ET.parse(core / "res/xml/home_recent.xml")
    nodes = [n for n in xml.iter() if n.get(ANDROID + "key") == "prefs_key_home_recent_clear_action_os4"]
    assert len(nodes) == 1 and nodes[0].get(ANDROID + "persistent") == "false"
    array = nodes[0].get(APP + "entryValues").split("/")[1]
    values = ET.parse(core / "res/values/arrays_app.xml").find(f".//string-array[@name='{array}']")
    assert [v.text for v in values] == ["0", "1", "2"]

    page = (core / "java/com/sevtinge/hyperceiler/hooker/home/HomeRecentSettings.java").read_text("utf-8")
    start = page.index("    private void initClearActionForOS4()")
    method = page[start:page.index("\n    }", start) + 6]
    keys = [line for line in page.splitlines() if "private static final String" in line and "_CLEAR =" in line]
    assert len(keys) == 2
    files = [utils / "PrefsBridge.java", utils / "prefs/PrefType.java"]
    for name, body in STUBS.items():
        package, cls = name.rsplit(".", 1)
        path = temp / (cls + ".java")
        path.write_text(f"package {package};\n{body}\n", encoding="utf-8")
        files.append(path)
    cases = temp / "ClearActionTest.java"
    cases.write_text(test.replace("// UI_CALLBACK", "\n".join(keys + [method])), encoding="utf-8")
    return files + [cases]


def main():
    with tempfile.TemporaryDirectory() as folder:
        sources = prepare(ROOT, Path(folder))
        subprocess.run(["javac", "--release", "17", "-encoding", "UTF-8", "-d", folder, *sources], check=True)
        subprocess.run(["java", "-ea", "-cp", folder, "ClearActionTest"], check=True)


if __name__ == "__main__":
    main()
