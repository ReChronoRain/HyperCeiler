#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Test the production editor against all host keys without an Android device."""
from pathlib import Path
import subprocess
import tempfile
import xml.etree.ElementTree as ET

CORE = Path(__file__).resolve().parents[2] / "library/core/src/main"
BASE = "com.sevtinge.hyperceiler."
EDITOR = BASE + "sub.CustomBackgroundSettings"
ANDROID = "{http://schemas.android.com/apk/res/android}"
APP = "{http://schemas.android.com/apk/res-auto}"
STUBS = {
    "android.os.Bundle": """
public class Bundle {
    public String key;
    public String getString(String name) {assert name.equals("key"); return key;}
}""",
    "androidx.annotation.NonNull": "public @interface NonNull {}",
    "androidx.preference.Preference": """
public class Preference {
    public interface OnPreferenceChangeListener {boolean onPreferenceChange(Preference p, Object value);}
    public OnPreferenceChangeListener listener;
    public void setOnPreferenceChangeListener(OnPreferenceChangeListener l) {listener=l;}
}""",
    "androidx.preference.SwitchPreference": """
public class SwitchPreference extends Preference {
    public boolean checked;
    public void setChecked(boolean v) {checked=v;}
}""",
    "fan.pickerwidget.color.HSLColor": """
public class HSLColor {
    public int color;
    public HSLColor(int c) {color=c;}
}""",
    "fan.preference.ColorPickerPreference": """
public class ColorPickerPreference extends androidx.preference.Preference {
    public int color;
    public void setColor(int c) {color=c;}
}""",
    "fan.preference.SeekBarPreferenceCompat": """
public class SeekBarPreferenceCompat extends androidx.preference.Preference {
    public int value;
    public void setCurrentValue(int v) {value=v;}
}""",
    BASE + "core.R": """
public class R {public static class xml {public static final int various_dialog_custom_background=1;}}""",
    BASE + "common.utils.PrefsBridge": """
import java.util.*;
public class PrefsBridge {
    public static Map<String,Object> values = new HashMap<>();
    public static int writes;
    public static int getInt(String k,int d) {return (int)values.getOrDefault(k,d);}
    public static boolean getBoolean(String k,boolean d) {return (boolean)values.getOrDefault(k,d);}
    public static void putByApp(String k,Object v) {writes++;values.put(k,v);}
}""",
    BASE + "dashboard.SettingsPreferenceFragment": """
import android.os.Bundle;
import androidx.preference.*;
import fan.preference.*;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
public abstract class SettingsPreferenceFragment {
    public Bundle args;
    public boolean finished;
    public int lookups;
    public final SwitchPreference master=new SwitchPreference(), blur=new SwitchPreference();
    public final ColorPickerPreference color=new ColorPickerPreference();
    public final SeekBarPreferenceCompat corner=new SeekBarPreferenceCompat(), radius=new SeekBarPreferenceCompat();
    public abstract int getPreferenceScreenResId();
    public abstract void initPrefs();
    public void finish() {finished=true;}
    public Bundle getArguments() {return args;}
    public boolean hasKey(String key) {return PrefsBridge.values.containsKey(key);}
    @SuppressWarnings("unchecked")
    public <T extends Preference> T findPreference(String key) {
        lookups++;
        return (T) switch (key) {
            case "prefs_key_custom_background_enabled" -> master;
            case "prefs_key_custom_background_color" -> color;
            case "prefs_key_custom_background_corner_radius" -> corner;
            case "prefs_key_custom_background_blur_enabled" -> blur;
            case "prefs_key_custom_background_blur_radius" -> radius;
            default -> throw new AssertionError(key);
        };
    }
}""",
    "check.Editor": """
import android.os.Bundle;
import com.sevtinge.hyperceiler.sub.CustomBackgroundSettings;
import fan.pickerwidget.color.HSLColor;
import static com.sevtinge.hyperceiler.common.utils.PrefsBridge.*;
public class Editor {
    static CustomBackgroundSettings open(Bundle args) {
        int before=writes;
        CustomBackgroundSettings editor=new CustomBackgroundSettings();
        editor.args=args;
        editor.initPrefs();
        assert writes==before;
        return editor;
    }
    public static void main(String[] hosts) {
        assert open(null).finished;
        Bundle args=new Bundle();
        for (String key : new String[]{null,"","  "}) {
            args.key=key;
            var page=open(args);
            assert page.finished && page.lookups==0;
        }
        int index=0;
        for (String key : hosts) {
            args.key=key;
            var page=open(args);
            assert !page.finished && page.lookups==5;
            assert !page.master.checked && !page.blur.checked;
            assert page.color.color==0x7DFFFFFF && page.corner.value==18 && page.radius.value==60;
            int tint=index==0 ? -1 : 0x80123400+index;
            page.master.listener.onPreferenceChange(page.master,true);
            page.color.listener.onPreferenceChange(page.color,new HSLColor(tint));
            page.corner.listener.onPreferenceChange(page.corner,index);
            page.blur.listener.onPreferenceChange(page.blur,true);
            page.radius.listener.onPreferenceChange(page.radius,index*10);
            assert getBoolean(key+"_custom_enable",false) && getBoolean(key+"_blur_enabled",false);
            assert getInt(key+"_color",0)==tint && getInt(key+"_corner_radius",-1)==index;
            assert getInt(key+"_blur_radius",-1)==index*10;
            var reopened=open(args);
            assert reopened.master.checked && reopened.blur.checked;
            assert reopened.color.color==tint && reopened.corner.value==index && reopened.radius.value==index*10;
            index++;
        }
        assert writes==hosts.length*5 && writes==values.size();
        System.out.println("PASS editor defaults, missing routes, explicit white, zero values and "+writes+" scoped keys");
    }
}""",
}


def main():
    xml = CORE / "res/xml"
    hosts = sorted({node.get(ANDROID + "key") for file in xml.glob("*.xml")
                    for node in ET.parse(file).iter() if node.get(ANDROID + "fragment") == EDITOR})
    assert len(hosts) >= 6 and all(hosts)
    controls = {node.get(ANDROID + "key"): node for node in
                ET.parse(xml / "various_dialog_custom_background.xml").iter() if node.get(ANDROID + "key")}
    assert len(controls) == 5 and all(n.get(ANDROID + "persistent") == "false" for n in controls.values())
    color, corner, radius = [controls["prefs_key_custom_background_" + key]
                             for key in ("color", "corner_radius", "blur_radius")]
    assert int(color.get(ANDROID + "defaultValue"), 0) == 0x7DFFFFFF
    assert (corner.get(APP + "defaultValue"), corner.get(APP + "format")) == ("18", "%s dp")
    assert (radius.get(APP + "defaultValue"), radius.get(APP + "format")) == ("60", "%s px")
    with tempfile.TemporaryDirectory() as tmp:
        files = [CORE / "java" / (EDITOR.replace(".", "/") + ".java")]
        for name, body in STUBS.items():
            pkg, _, cls = name.rpartition(".")
            f = Path(tmp) / (cls + ".java")
            f.write_text(f"package {pkg};\n{body}\n", encoding="utf8")
            files.append(f)
        subprocess.run(["javac", "--release", "17", "-encoding", "UTF-8", "-d", tmp, *files], check=True)
        subprocess.run(["java", "-ea", "-cp", tmp, "check.Editor", *hosts], check=True)


if __name__ == "__main__":
    main()
