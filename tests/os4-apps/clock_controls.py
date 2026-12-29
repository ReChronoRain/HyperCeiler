# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the clock fragments against phone/tablet and width preference doubles."""
from pathlib import Path
import subprocess
import tempfile
import xml.etree.ElementTree as ET

lib = Path(__file__).resolve().parents[2] / "library"
core = lib / "core/src/main"
pages = core / "java/com/sevtinge/hyperceiler/hooker/systemui/statusbar"
clock = lib / "libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui/statusbar/clock"
layout = ET.parse(core / "res/xml/system_ui_status_bar_new_clock_indicator_1.xml")
android = "{http://schemas.android.com/apk/res/android}"
app = "{http://schemas.android.com/apk/res-auto}"
width = next(n for n in layout.iter() if n.get(android + "key", "").endswith("_fixedcontent_width_1"))
assert width.get(app + "minValue") == width.get(app + "defaultValue") == "30"
assert "avoidIsland && fixedWidth <= 30" in (clock / "StatusBarClockNew.kt").read_text("utf8")

stubs = """
import java.util.HashMap;

class R {
    static class xml {
        static final int system_ui_status_bar_new_clock_indicator = 1;
        static final int system_ui_status_bar_new_clock_indicator_1 = 2;
    }
}
class Preference {
    interface Listener { boolean change(Preference p, Object value); }
    Listener listener;
    boolean visible = true, enabled = true;
    void setOnPreferenceChangeListener(Listener l) { listener = l; }
    void setVisible(boolean v) { visible = v; }
    void setEnabled(boolean e) { enabled = e; }
    void propose(Object v) { if (listener != null && !listener.change(this, v)) throw new AssertionError(); }
}
class SwitchPreference extends Preference {
    boolean checked;
    boolean isChecked() { return checked; }
}
class PreferenceCategory extends Preference {}
class SeekBarPreferenceCompat extends Preference {
    int width;
    int getCurrentValue() { return width; }
    int getMinValue() { return 30; }
}
abstract class DashboardFragment {
    boolean tablet, islands;
    HashMap<String, Preference> prefs = new HashMap<>();
    boolean isPad() { return tablet; }
    boolean isMoreHyperOSVersion(float level) { return islands && level == 3f; }
    void setPreVisible(Preference p, boolean v) { p.setVisible(v); }
    @SuppressWarnings("unchecked")
    <T extends Preference> T findPreference(String key) { return (T) prefs.get(key); }
    abstract int getPreferenceScreenResId();
    abstract void initPrefs();
}
"""
checks = """
class Check {
    static final String PREFIX = "prefs_key_system_ui_statusbar_clock_";
    public static void main(String[] args) {
        for (boolean tablet : new boolean[]{false, true}) {
            for (boolean checked : new boolean[]{false, true}) {
                var page = new NewClockIndicatorSettings();
                var pad = new PreferenceCategory();
                var master = new SwitchPreference();
                page.tablet = tablet;
                page.prefs.put(PREFIX + "pad_show", pad);
                page.prefs.put(PREFIX + "all_status_enable", master);
                master.checked = checked;
                page.initPrefs();
                assert pad.visible == (tablet && checked);
                for (boolean next : new boolean[]{false, true, false}) {
                    master.propose(next);
                    master.checked = next;
                    assert pad.visible == (tablet && next);
                }
            }
        }
        for (boolean supported : new boolean[]{false, true}) {
            for (int size : new int[]{30, 31, 56, 120}) {
                var page = new NewClockIndicatorLayoutSettings();
                var avoid = new SwitchPreference();
                var width = new SeekBarPreferenceCompat();
                page.islands = supported;
                page.prefs.put(PREFIX + "avoid_island", avoid);
                page.prefs.put(PREFIX + "fixedcontent_width_1", width);
                width.width = size;
                avoid.checked = true;
                page.initPrefs();
                assert avoid.visible == supported;
                if (!supported) {
                    assert width.listener == null;
                    continue;
                }
                assert avoid.enabled == (size == 30);
                for (int next : new int[]{31, 120, 30}) {
                    width.propose(next);
                    width.width = next;
                    assert avoid.enabled == (next == 30) && avoid.checked;
                }
            }
        }
        System.out.println("PASS phone and tablet master changes, island support, automatic/fixed width and persistence");
    }
}
"""

with tempfile.TemporaryDirectory() as temp:
    path = Path(temp) / "Check.java"
    sources = []
    for name in ["NewClockIndicatorSettings", "NewClockIndicatorLayoutSettings"]:
        fragment = (pages / (name + ".java")).read_text("utf8")
        sources.append(fragment[fragment.index("public class "):].replace("public class ", "class ", 1))
    path.write_text(stubs + "\n".join(sources) + checks, encoding="utf8")
    subprocess.run(["javac", "-encoding", "UTF-8", "Check.java"], check=True, cwd=temp)
    subprocess.run(["java", "-ea", "Check"], check=True, cwd=temp)
