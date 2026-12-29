#!/usr/bin/env python3
"""Exercise the actual control-center callbacks with an in-memory settings sink."""
from pathlib import Path
import subprocess
import tempfile
import xml.etree.ElementTree as ET

main = Path(__file__).resolve().parents[2] / 'library/core/src/main'
source = main / 'java/com/sevtinge/hyperceiler/hooker/systemui/ControlCenterSettings.java'
key = 'prefs_key_system_control_center_old_qs_grid_columns'
xml = ET.parse(main / 'res/xml/system_ui_control_center.xml')
node, = [n for n in xml.iter() if n.get('{http://schemas.android.com/apk/res/android}key') == key]
attrs = {k.split('}')[-1]: v for k, v in node.attrib.items()}
assert [int(attrs[k]) for k in ('minValue', 'maxValue', 'stepValue', 'defaultValue')] == [3, 7, 1, 5]

with tempfile.TemporaryDirectory() as tmp:
    out = Path(tmp)
    def java(name, body):
        package, _, cls = name.rpartition('.')
        prefix = 'package ' + package + ';\n' if package else ''
        (out / (cls + '.java')).write_text(prefix + body, encoding='utf-8')

    hc = 'com.sevtinge.hyperceiler.'
    java('android.content.Intent', """
public class Intent {
    public Object mode, key;
    public Intent(Object activity, Class<?> target) {}
    public void putExtra(String name, Object value) {
        if ("mode".equals(name)) mode=value;
        if ("key".equals(name)) key=value;
    }
}""")
    java('android.provider.Settings', """
public class Settings {
    public static class Secure {
        public static int writes, last;
        public static boolean denied;
        public static boolean putInt(Object resolver, String key, int count) {
            if (!"sysui_qqs_count".equals(key)) throw new AssertionError();
            writes++;
            if (denied) throw new SecurityException();
            last=count;
            return true;
        }
    }
}""")
    java('android.os.Bundle', 'public class Bundle { public void putString(String k, String v) {} }')
    java('androidx.preference.Preference', """
public class Preference {
    public interface OnPreferenceClickListener {boolean click(Preference p);}
    public interface OnPreferenceChangeListener {boolean change(Preference p,Object v);}
    public OnPreferenceClickListener click;
    public OnPreferenceChangeListener change;
    public String key;
    public String getKey(){return key;}
    public void setOnPreferenceClickListener(OnPreferenceClickListener l){click=l;}
    public void setOnPreferenceChangeListener(OnPreferenceChangeListener l){change=l;}
}""")
    java('fan.preference.SeekBarPreferenceCompat', """
public class SeekBarPreferenceCompat extends androidx.preference.Preference {
    public int current=5;
    public int getCurrentValue(){return current;}
    public int getMinValue(){return 3;}
    public int getMaxValue(){return 7;}
    public boolean release(Object v) {
        if (!change.change(this,v)) return false;
        current=(int)v;
        return true;
    }
}""")
    java(hc+'dashboard.DashboardFragment', """
import android.content.Intent;
import androidx.preference.Preference;
import fan.preference.SeekBarPreferenceCompat;
public abstract class DashboardFragment {
    public abstract int getPreferenceScreenResId();
    public abstract void initPrefs();
    public final java.util.Map<String,Preference> rows=new java.util.HashMap<>();
    public Intent last;
    public DashboardFragment requireContext(){return this;}
    public DashboardFragment requireActivity(){return this;}
    public DashboardFragment getPreferenceScreen(){return this;}
    public Object getContentResolver(){return this;}
    public void addPreference(Object p){}
    public String getString(int id){return "";}
    public void startActivity(Intent intent){last=intent;}
    @SuppressWarnings("unchecked")
    public <T extends Preference> T findPreference(String k) {
        Preference p=rows.computeIfAbsent(k,x->x.endsWith("grid_columns")?new SeekBarPreferenceCompat():new Preference());
        p.key=k;
        return (T)p;
    }
}""")
    java(hc+'sub.SubPickerActivity', 'public class SubPickerActivity {public static final int ALL_APPS_MODE=73;}')
    java(hc+'common.log.AndroidLog', 'public class AndroidLog {public static void w(String t,String m,Throwable e){}}')
    java(hc+'prefs.RecommendPreference', """
public class RecommendPreference {
    public RecommendPreference(Object c){}
    public void addRecommendView(Object...args){}
}""")
    java(hc+'core.R', """
public class R {
    public static class string {public static int system_ui_statusbar_clock_title,system_ui_statusbar_title;}
    public static class xml {public static int system_ui_control_center;}
}""")
    java(hc+'hooker.systemui.StatusBarSettings','public class StatusBarSettings {}')
    java('Check', """
import android.provider.Settings.Secure;
import com.sevtinge.hyperceiler.hooker.systemui.ControlCenterSettings;
import fan.preference.SeekBarPreferenceCompat;
public class Check {
    public static void main(String[] args) {
        var page=new ControlCenterSettings();
        page.initPrefs();
        assert Secure.writes==0;
        for (String suffix:new String[]{"control_center_expand_notification","focus_notification_list"}) {
            String key="prefs_key_system_ui_"+suffix;
            var item=page.rows.get(key);
            assert item.click.click(item);
            assert key.equals(page.last.key) && page.last.mode.equals(73);
        }
        SeekBarPreferenceCompat p=page.findPreference("prefs_key_system_control_center_old_qs_grid_columns");
        assert p.release(5) && Secure.writes==0;
        for (int count=3;count<=7;count++) {
            int before=Secure.writes;
            assert p.release(count) && Secure.last==count && Secure.writes==before+1;
            assert p.release(count) && Secure.writes==before+1;
        }
        for (Object bad:new Object[]{-1,2,8,"5",true,null}) assert !p.release(bad);
        assert Secure.writes==5 && p.current==7;
        Secure.denied=true;
        assert p.release(4) && p.current==4 && Secure.last==7;
        System.out.println("PASS 3..7, duplicate release, invalid values, denied mirror and both picker keys");
    }
}
""")
    subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8', '-d', str(out),
                    str(source), *map(str, out.glob('*.java'))], check=True)
    subprocess.run(['java', '-ea', '-cp', str(out), 'Check'], check=True)
