# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the real mobile settings fragment against an instrumented preference fixture. JDK 17+."""
from pathlib import Path
import argparse
import os
import shutil
import subprocess
import tempfile
from xml.etree import ElementTree as ET


HERE = Path(__file__).resolve().parent
ROOT = next((p for p in HERE.parents if (p/'library/core/src/main').is_dir()),None)
FIXTURES = {
    'DeviceHelper': '''package com.sevtinge.hyperceiler.libhook.utils.api;
public final class DeviceHelper {
    public static int os;
    public static boolean pad;
    public static final class System {
        public static boolean isHyperOSVersion(float value){return os==value;}
        public static boolean isMoreHyperOSVersion(float value){return os>=value;}
        public static boolean isMoreSmallVersion(int patch,float value){return os>value;}
    }
    public static final class Miui { public static boolean isPad(){return pad;} }
}''',
    'R': '''package com.sevtinge.hyperceiler.core;
public class R {
    public static class xml {public static final int system_ui_status_bar_mobile=40;}
    public static class string {
        public static final int system_ui_statusbar_iconmanage_nosupport_mobile_network=41;
        public static final int system_ui_mobile_signal_override=42;
    }
}''',
    'Preference': '''package androidx.preference;
public class Preference {
    public boolean enabled=true;
    public int summary=0;
    public interface Listener {boolean onChange(Preference p,Object value);}
    Listener listener;
    public void setEnabled(boolean v){enabled=v;}
    public void setSummary(int v){summary=v;}
    public void setSummary(String s){summary=s.isEmpty()?0:-1;}
    public void setOnPreferenceChangeListener(Listener l){listener=l;}
    public void change(Object v){if(!enabled||!listener.onChange(this,v))throw new AssertionError();}
}''',
    'SwitchPreference': '''package androidx.preference;
public class SwitchPreference extends Preference {
    public boolean checked;
    public int writes;
    public boolean isChecked(){return checked;}
    public void setChecked(boolean value){if(checked!=value)writes++;checked=value;}
    public void user(boolean value){change(value);setChecked(value);}
}''',
    'DropDownPreference': '''package fan.preference;
public class DropDownPreference extends androidx.preference.Preference {}''',
    'DashboardFragment': '''package com.sevtinge.hyperceiler.dashboard;
import androidx.preference.*;
import fan.preference.DropDownPreference;
public abstract class DashboardFragment {
    public int initial;
    public final SwitchPreference a=new SwitchPreference(),b=new SwitchPreference();
    public final Preference dual=new Preference();
    public final DropDownPreference mode=new DropDownPreference();
    public abstract void initPrefs();
    public abstract int getPreferenceScreenResId();
    public DashboardFragment getSharedPreferences(){return this;}
    public String getString(String k,String def){if(!k.endsWith("_network_signal_mode"))throw new AssertionError(k);return ""+initial;}
    public void setPreVisible(Preference ignored,boolean show){}
    public void setFuncHint(Preference ignored,int choice){}
    @SuppressWarnings("unchecked")
    public <T extends Preference>T findPreference(String k){
        return (T)switch(k){
            case "prefs_key_system_ui_status_bar_icon_mobile_network_hide_card_1" -> a;
            case "prefs_key_system_ui_status_bar_icon_mobile_network_hide_card_2" -> b;
            case "prefs_key_system_ui_status_bar_icon_mobile_network_signal_mode" -> mode;
            case "prefs_key_system_ui_statusbar_iconmanage_mobile_network" -> dual;
            case "prefs_key_system_ui_status_bar_icon_small_hd","prefs_key_system_ui_status_bar_icon_big_hd",
                 "prefs_key_system_ui_status_bar_icon_new_hd" -> new DropDownPreference();
            default -> throw new AssertionError(k);
        };
    }
}''',
    'Run': '''import com.sevtinge.hyperceiler.hooker.systemui.statusbar.MobileNetworkSettings;
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper;
public class Run {
    static void check(MobileNetworkSettings ui,int mode,int expected,boolean os4){
        boolean available=os4?mode==0:mode<2;
        boolean dual=mode==0&&expected==0;
        int bits=(ui.a.checked?1:0)|(ui.b.checked?2:0);
        int description=available?0:os4?42:41;
        if(bits!=expected||ui.a.enabled!=available||ui.b.enabled!=available||ui.dual.enabled!=dual
            ||ui.a.summary!=description||ui.b.summary!=description||ui.dual.summary!=(dual?0:os4&&mode!=0?42:41)){
            throw new AssertionError("OS="+DeviceHelper.os+" pad="+DeviceHelper.pad+" mode="+mode+
                " saved="+expected+" observed="+bits+" simSwitchEnabled="+ui.a.enabled);
        }
    }
    public static void main(String[] args){
        int entries=0,changes=0;
        for(int os:new int[]{4,3,2})for(boolean pad:new boolean[]{false,true}){
            DeviceHelper.os=os;DeviceHelper.pad=pad;
            boolean preserve=os==4&&!pad;
            for(int first:new int[]{2,1,3,0})for(int initial:new int[]{3,2,1,0}){
                var page=new MobileNetworkSettings();page.initial=first;
                page.a.checked=(initial&1)!=0;page.b.checked=(initial&2)!=0;page.initPrefs();
                int expected=!preserve&&first>=2?0:initial;
                check(page,first,expected,preserve);entries++;
                for(int now:new int[]{0,1,2,3,1,0}){
                    if(!preserve&&now>=2)expected=0;
                    page.mode.change(""+now);check(page,now,expected,preserve);changes++;
                }
                if(preserve&&(page.a.writes!=0||page.b.writes!=0))throw new AssertionError("implicit SIM write");
                page.a.user(!page.a.checked);expected^=1;check(page,0,expected,preserve);
                page.b.user(!page.b.checked);expected^=2;check(page,0,expected,preserve);
            }
        }
        System.out.println("PASS "+entries+" entries, "+changes+" mode transitions; no implicit SIM changes on OS4 phones; old OS and tablets unchanged");
    }
}'''}


def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--root',type=Path,default=ROOT)
    parser.add_argument('--candidate',type=Path)
    args=parser.parse_args()
    assert args.root,'Pass --root /path/to/HyperCeiler'
    core=args.root/'library/core/src/main'
    ui=args.candidate or core/'java/com/sevtinge/hyperceiler/hooker/systemui/statusbar/MobileNetworkSettings.java'
    options=ET.parse(core/'res/values/arrays_app.xml').find("string-array[@name='status_bar_icon_signal_mode_value']")
    assert [v.text for v in options]==['0','1','2','3']
    with tempfile.TemporaryDirectory(dir=HERE) as d:
        tmp=Path(d)
        shutil.copyfile(ui,tmp/'MobileNetworkSettings.java')
        for name,text in FIXTURES.items():
            (tmp/(name+'.java')).write_text(text,encoding='utf8')
        env=dict(os.environ,JAVA_TOOL_OPTIONS='-XX:-UsePerfData -Djava.io.tmpdir='+d)
        subprocess.run(['javac','--release','17','-encoding','UTF-8','-sourcepath','none','-d','.',
                        *(f.name for f in tmp.glob('*.java'))],cwd=d,check=True,env=env)
        return subprocess.run(['java','-cp','.','Run'],cwd=d,env=env).returncode


if __name__=='__main__':
    raise SystemExit(main())
