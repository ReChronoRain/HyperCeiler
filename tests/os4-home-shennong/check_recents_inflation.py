"""Check OS4 recents XML inflation with AndroidX TwoStatePreference's two reads."""
import subprocess
import tempfile
from pathlib import Path
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[2] / "library/core/src/main"
ANDROID = "{http://schemas.android.com/apk/res/android}"
TEST = """
import java.util.*;

class PrefsDataStore {
    static final Map<String,Boolean> values = new HashMap<>();
    static int writes;
    public boolean getBoolean(String key, boolean fallback) {
        return values.getOrDefault(key, fallback);
    }
    void putBoolean(String key, boolean value) {
        writes++;
        values.put(key, value);
    }
}

class Screen {
    static class R { static class xml { static final int home_recent = 1; } }
    boolean os4 = true, fail;
    PrefsDataStore store = new PrefsDataStore();
    Screen getPreferenceManager() { return this; }
    PrefsDataStore getPreferenceDataStore() { return store; }
    void setPreferenceDataStore(PrefsDataStore value) { store = value; }
    boolean isHyperOSVersion(float version) { return os4 && version == 4f; }

    public void setPreferencesFromResource(int resId, String rootKey) {
        assert "sub".equals(rootKey);
        if (fail) throw new IllegalStateException();
        for (String key : InflateTest.keys) {
            boolean checked = store.getBoolean(key, false);
            assert checked == PrefsDataStore.values.getOrDefault(key, false);
            if (store.getBoolean(key, !checked) != checked) store.putBoolean(key, checked);
        }
    }
}

class InflateTest extends Screen {
    static String[] keys;
    // METHOD

    public static void main(String[] args) {
        keys = args;
        for (int mode = 0; mode < 4; mode++) {
            var page = new InflateTest();
            if (mode == 1) page.os4 = false;
            if (mode == 2) page.store = new PrefsDataStore() {};
            var original = page.store;
            var values = PrefsDataStore.values;
            values.clear();
            for (int i = 0; i < keys.length; i += 2) values.put(keys[i], i % 4 == 0);
            var before = new HashMap<>(values);
            PrefsDataStore.writes = 0;
            page.setPreferencesFromResource(mode == 3 ? 2 : 1, "sub");
            assert page.store == original;
            assert PrefsDataStore.writes == (mode == 0 ? 0 : keys.length / 2);
            if (mode == 0) assert before.equals(values);
            for (var e : before.entrySet()) assert values.get(e.getKey()).equals(e.getValue());
            page.store.putBoolean(keys[1], true);
            assert page.store.getBoolean(keys[1], false);
            page.store.putBoolean(keys[1], false);
            assert !page.store.getBoolean(keys[1], true);
            page.fail = true;
            try {
                page.setPreferencesFromResource(1, "sub");
                throw new AssertionError();
            } catch (IllegalStateException expected) {
                assert page.store == original;
            }
        }
        System.out.println("PASS " + keys.length + " recents switches, missing keys, edits, legacy, custom store, other XML and exceptions");
    }
}
"""


def main():
    xml = ET.parse(ROOT / "res/xml/home_recent.xml")
    switches = [n for n in xml.iter() if n.tag.endswith("SwitchPreference")]
    assert switches and all(n.get(ANDROID + "defaultValue") == "false" for n in switches)
    keys = [n.attrib[ANDROID + "key"] for n in switches]
    assert len(set(keys)) == len(keys) and len(keys) >= 2
    page = (ROOT / "java/com/sevtinge/hyperceiler/hooker/home/HomeRecentSettings.java").read_text("utf-8")
    start = page.index("    public void setPreferencesFromResource(")
    method = page[start:page.index("\n    }", start) + 6]
    with tempfile.TemporaryDirectory() as folder:
        source = Path(folder) / "InflateTest.java"
        source.write_text(TEST.replace("// METHOD", method), encoding="utf-8")
        subprocess.run(["javac", "--release", "17", "-encoding", "UTF-8", "-d", folder, source], check=True)
        subprocess.run(["java", "-ea", "-cp", folder, "InflateTest", *keys], check=True)


if __name__ == "__main__":
    main()
