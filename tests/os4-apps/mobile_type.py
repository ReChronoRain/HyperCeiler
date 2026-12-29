# SPDX-License-Identifier: AGPL-3.0-or-later
"""Regression for the single network type display group, using the real fragment. JDK 17+."""
import argparse
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
from xml.etree import ElementTree as ET

HERE = Path(__file__).resolve().parent
ROOT = next((p for p in HERE.parents if (p/'library/core/src/main').is_dir()), None)
MODE = 'prefs_key_system_ui_status_bar_icon_show_mobile_network_type'
SWITCH = 'prefs_key_system_ui_statusbar_mobile_type_enable'
GROUP = 'prefs_key_system_ui_statusbar_mobile_type_group'
ANDROID = '{http://schemas.android.com/apk/res/android}'
APP = '{http://schemas.android.com/apk/res-auto}'
FILES = {
    'R': '''package com.sevtinge.hyperceiler.core;
public class R {
    public static class xml { public static final int system_ui_status_bar_mobile_network_type=90; }
    public static class string { public static final int system_ui_status_bar_mobile_type_single_desc=91; }
}''',
    'NonNull': 'package androidx.annotation; public @interface NonNull {}',
    'Preference': '''package androidx.preference;
public class Preference {
    public boolean enabled=true, visible=true;
    public int description;
    public interface OnPreferenceChangeListener { boolean onPreferenceChange(Preference p,Object o); }
    OnPreferenceChangeListener listener;
    public void setOnPreferenceChangeListener(OnPreferenceChangeListener l){listener=l;}
    public boolean callChangeListener(Object v){return listener.onPreferenceChange(this,v);}
    public void setEnabled(boolean v){enabled=v;}
    public void setVisible(boolean v){visible=v;}
    public void setSummary(int id){description=id;}
    public void setSummary(CharSequence text){description=text.length()==0?0:-1;}
}''',
    'PreferenceCategory': 'package androidx.preference; public class PreferenceCategory extends Preference {}',
    'SwitchPreference': '''package androidx.preference;
public class SwitchPreference extends Preference {
    public boolean checked;
    public void setChecked(boolean v){checked=v;}
}''',
    'DropDownPreference': '''package fan.preference;
public class DropDownPreference extends androidx.preference.Preference {}''',
    'PrefsBridge': '''package com.sevtinge.hyperceiler.common.utils;
public class PrefsBridge {
    public static int prior;
    public static int getStringAsInt(String k,int def){
        if(!k.equals("@MODE@"))throw new AssertionError(k);
        return prior;
    }
}''',
    'DashboardFragment': '''package com.sevtinge.hyperceiler.dashboard;
import androidx.preference.*;
import fan.preference.DropDownPreference;
public abstract class DashboardFragment {
    public final SwitchPreference single=new SwitchPreference();
    public final PreferenceCategory group=new PreferenceCategory();
    public final DropDownPreference dropdown=new DropDownPreference();
    public abstract int getPreferenceScreenResId();
    public abstract void initPrefs();
    @SuppressWarnings("unchecked")
    public <T extends Preference> T findPreference(String key){
        return (T) switch(key){
            case "@MODE@" -> dropdown;
            case "@SWITCH@" -> single;
            case "@GROUP@" -> group;
            default -> throw new AssertionError(key);
        };
    }
}''',
    'Run': '''import com.sevtinge.hyperceiler.hooker.systemui.statusbar.MobileNetworkTypeSettings;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
public class Run {
    static void check(MobileNetworkTypeSettings page,int prior,int now,boolean checked){
        boolean available=now!=3;
        if(page.single.enabled!=available || page.group.visible!=available
                || page.single.description!=(available?0:91) || page.single.checked!=checked){
            throw new AssertionError("mode "+prior+" -> "+now+" group.visible="+page.group.visible+
                    " single.enabled="+page.single.enabled+" single.checked="+page.single.checked);
        }
    }
    public static void main(String[] args){
        int cases=0;
        for(int initial=0;initial<=4;initial++) for(int target=0;target<=4;target++){
            for(boolean prior:new boolean[]{true,false}){
                PrefsBridge.prior=initial;
                var page=new MobileNetworkTypeSettings();
                page.single.checked=prior;
                page.initPrefs();
                boolean checked=prior && initial!=3;
                check(page,initial,initial,checked);
                int previous=initial;
                for(int current:new int[]{target,3,target,initial,3,0}){
                    if(!page.dropdown.callChangeListener(String.valueOf(current)))throw new AssertionError();
                    checked=checked && current!=3;
                    check(page,previous,current,checked);
                    previous=current;
                }
                cases++;
            }
        }
        System.out.println("PASS "+cases+" page setups, "+(cases*6)+" mode changes, dependency and reset intact");
    }
}'''}


def run():
    parser = argparse.ArgumentParser()
    parser.add_argument('--root', type=Path, default=ROOT)
    parser.add_argument('--candidate', type=Path)
    args = parser.parse_args()
    assert args.root, 'Pass --root /path/to/HyperCeiler'
    src = args.root/'library/core/src/main'
    page = args.candidate or src/'java/com/sevtinge/hyperceiler/hooker/systemui/statusbar/MobileNetworkTypeSettings.java'
    xml = ET.parse(src/'res/xml/system_ui_status_bar_mobile_network_type.xml')
    rows = {e.get(ANDROID+'key'):e for e in xml.iter() if e.get(ANDROID+'key')}
    assert rows[GROUP].get(ANDROID+'dependency') == SWITCH and len(rows[GROUP]) == 9
    assert rows[SWITCH].tag == 'SwitchPreference' and rows[MODE].get(ANDROID+'defaultValue') == '0'
    array = rows[MODE].get(APP+'entryValues').split('/')[-1]
    options = ET.parse(src/'res/values/arrays_app.xml').find(f"string-array[@name='{array}']")
    assert [item.text for item in options] == ['0','1','2','3','4']
    with tempfile.TemporaryDirectory(dir=HERE) as work:
        folder = Path(work)
        shutil.copyfile(page, folder/'MobileNetworkTypeSettings.java')
        for name, content in FILES.items():
            content = content.replace('@MODE@',MODE).replace('@GROUP@',GROUP).replace('@SWITCH@',SWITCH)
            (folder/(name+'.java')).write_text(content, encoding='utf8')
        env = dict(os.environ, JAVA_TOOL_OPTIONS='-XX:-UsePerfData -Djava.io.tmpdir='+work)
        subprocess.run(['javac','--release','17','-encoding','UTF-8','-d','.','-sourcepath','none',
                        *(p.name for p in folder.glob('*.java'))], check=True,cwd=work,env=env)
        return subprocess.run(['java','-cp','.','Run'],cwd=work,env=env).returncode


if __name__ == '__main__':
    raise SystemExit(run())
