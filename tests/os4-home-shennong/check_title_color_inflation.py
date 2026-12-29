"""Regression for title-color migration at inflation, before the first user edit."""
import subprocess
import tempfile
from pathlib import Path
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[2] / "library/core/src/main"
ANDROID = "{http://schemas.android.com/apk/res/android}"
KEY = "prefs_key_home_title_title_color_enable"
TEST = """
import java.util.*;

class TitleColorTest {
    static final String KEY = "prefs_key_home_title_title_color_enable";
    static final String COLOR = "prefs_key_home_title_title_color";
    final Map<String,Object> data = new HashMap<>();
    final SwitchPreference toggle = new SwitchPreference();
    final Picker picker = new Picker();
    boolean os4;
    int writes;

    // AndroidX TwoStatePreference reads with opposite defaults before persisting.
    // With a PreferenceDataStore this happens even when XML has no defaultValue.
    class SwitchPreference {
        boolean persistent, checked, initialized, visible;
        String getKey() { return KEY; }
        void setVisible(boolean value) { visible = value; }
        void setPersistent(boolean value) { persistent = value; }
        void setChecked(boolean value) {
            if (initialized && checked == value) return;
            checked = value;
            initialized = true;
            if (persistent && getBoolean(KEY, !value) != value) {
                writes++;
                data.put(KEY, value);
            }
        }
    }
    static class Picker {
        String dependency;
        void setDependency(String value) { dependency = value; }
    }

    TitleColorTest getSharedPreferences() { return this; }
    boolean contains(String key) { return data.containsKey(key); }
    boolean getBoolean(String key, boolean fallback) { return (boolean) data.getOrDefault(key, fallback); }
    int getInt(String key, int fallback) { return (int) data.getOrDefault(key, fallback); }
    boolean isHyperOSVersion(float version) { return os4 && version == 4f; }
    Picker findPreference(String key) { assert COLOR.equals(key); return picker; }
    void bind(SwitchPreference titleColorOverride) {
        // BIND
    }

    void run(boolean os4, Boolean override, Integer color, boolean persistent) {
        this.os4 = os4;
        if (override != null) data.put(KEY, override);
        if (color != null) data.put(COLOR, color);
        var before = new HashMap<>(data);
        toggle.persistent = persistent;
        toggle.setChecked(persistent && getBoolean(KEY, false));
        bind(toggle);
        assert writes == 0 && data.equals(before) : before + " -> " + data;
        assert toggle.visible == os4;
        if (os4) {
            boolean enabled = override != null ? override : color != null && color != -1;
            assert toggle.checked == enabled && toggle.persistent && KEY.equals(picker.dependency);
            for (boolean next : new boolean[]{!enabled, enabled}) {
                toggle.setChecked(next);
                before.put(KEY, next);
                assert data.equals(before);
            }
            assert writes == 2;
        } else {
            assert picker.dependency == null;
        }
    }

    public static void main(String[] args) {
        for (boolean os4 : new boolean[]{true, false}) {
            for (Boolean override : new Boolean[]{null, true, false}) {
                for (Integer color : new Integer[]{0xff126fc8, null, -1, 0}) {
                    new TitleColorTest().run(os4, override, color, Boolean.parseBoolean(args[0]));
                }
            }
        }
        new TitleColorTest().bind(null);
        System.out.println("PASS title color: 24 combinations, missing control, editing both ways");
    }
}
"""


def main():
    xml = ET.parse(ROOT / "res/xml/home_title_new.xml")
    switch, = [n for n in xml.iter() if n.get(ANDROID + "key") == KEY]
    assert switch.tag == "SwitchPreference" and switch.get(ANDROID + "defaultValue") is None
    persistent = switch.get(ANDROID + "persistent", "true")
    assert persistent in ("true", "false")
    page = (ROOT / "java/com/sevtinge/hyperceiler/hooker/home/HomeTitleSettings.java").read_text("utf-8")
    assert f'SwitchPreference titleColorOverride = findPreference("{KEY}");' in page
    begin = page.index("        if (titleColorOverride != null) {")
    code = page[begin:page.index("\n        }", begin) + 10]
    with tempfile.TemporaryDirectory() as tmp:
        java = Path(tmp) / "TitleColorTest.java"
        java.write_text(TEST.replace("// BIND", code), encoding="utf-8")
        subprocess.run(["javac", "--release", "17", "-encoding", "UTF-8", "-d", tmp, java], check=True)
        subprocess.run(["java", "-ea", "-cp", tmp, "TitleColorTest", persistent], check=True)


if __name__ == "__main__":
    main()
