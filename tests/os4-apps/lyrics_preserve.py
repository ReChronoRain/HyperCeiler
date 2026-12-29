# SPDX-License-Identifier: AGPL-3.0-or-later
"""Exercise the production page logic with the real preference cleanup helpers. JDK 17+, no Android or device."""
from pathlib import Path
import argparse,subprocess,tempfile,shutil,os,sys
import xml.etree.ElementTree as XML
HERE=Path(__file__).resolve().parent
ROOT=next((p for p in HERE.parents if (p/'library/core/src/main').is_dir()),None)
BASE='com.sevtinge.hyperceiler'
KEY='prefs_key_system_ui_statusbar_music_hide_clock'
def extract(src,start):
    i=src.index(start);a=src.index('{',i);depth=0
    for n in range(a,len(src)):
        if src[n]=='{':depth+=1
        if src[n]=='}':
            depth-=1
            if depth==0:return src[i:n+1]
    raise AssertionError(start)
STUBS={
'R':'''package com.sevtinge.hyperceiler.core;
public final class R {
 public static class xml { public static final int system_ui_status_bar_music=100; }
 public static class string {public static final int unsupported_system_func=1,supported_system_func=2,feature_doing_func=3;}
}''',
'DeviceHelper':'''package com.sevtinge.hyperceiler.libhook.utils.api;
public final class DeviceHelper {
 public static final class Miui {public static boolean pad;public static boolean isPad(){return pad;}}
 public static final class System {public static int sdk;public static boolean isMoreAndroidVersion(int min){return sdk>=min;}}
}''',
'Preference':'''package androidx.preference;
public class Preference {
 public boolean enabled=true;
 public int summary=8;
 public String getKey(){return "prefs_key_system_ui_statusbar_music_hide_clock";}
 public void setEnabled(boolean b){enabled=b;}
 public void setSummary(int x){summary=x;}
}''',
'SwitchPreference':'''package androidx.preference;
public class SwitchPreference extends Preference {public boolean checked; }''',
'DashboardFragment':'''package com.sevtinge.hyperceiler.dashboard;
import androidx.preference.*;
import com.sevtinge.hyperceiler.core.R;
import java.util.*;
public abstract class DashboardFragment {
 public static Map<String,Boolean> data=new HashMap<>();
 public static int removals;
 public SwitchPreference item;
 public static class PrefsBridge {public static void removeByApp(String k){data.remove(k);removals++;}}
 public Set<String> getSharedPreferences(){return data.keySet();}
 public SwitchPreference findPreference(String k){if(!k.equals("prefs_key_system_ui_statusbar_music_hide_clock"))throw new AssertionError();return item;}
 public abstract int getPreferenceScreenResId();
 public abstract void initPrefs();
 @METHODS@
}''',
'Run':'''import androidx.preference.*;
import com.sevtinge.hyperceiler.dashboard.DashboardFragment;
import com.sevtinge.hyperceiler.hooker.systemui.statusbar.FocusNotificationLyricsSettings;
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper;
import java.util.*;
public class Run extends DashboardFragment {
 public void initPrefs(){}
 public int getPreferenceScreenResId(){return 0;}
 static final String KEY="prefs_key_system_ui_statusbar_music_hide_clock", OTHER="prefs_key_system_ui_statusbar_music_click_clock";
 static void check(boolean value){if(!value)throw new AssertionError();}
 public static void main(String[] args){
  for(int sdk:new int[]{37,36,35})for(boolean pad:new boolean[]{false,true})for(Boolean prior:new Boolean[]{true,false,null}){
    DeviceHelper.System.sdk=sdk;DeviceHelper.Miui.pad=pad;
    boolean gated=pad||sdk>=36;
    data.clear();removals=0;data.put(OTHER,true);
    if(prior!=null)data.put(KEY,prior);
    Map<String,Boolean> snapshot=Map.copyOf(data);
    for(int visit=0;visit<2;visit++){
      var target=new FocusNotificationLyricsSettings();
      var item=new SwitchPreference();item.checked=Boolean.TRUE.equals(prior);target.item=item;
      target.initPrefs();
      check(item.enabled==!gated&&item.summary==(gated?1:8));
      check(item.checked==Boolean.TRUE.equals(prior));
      if(!data.equals(snapshot)||removals!=0)throw new AssertionError("Stored option removed on entry: sdk="+sdk+" pad="+pad+" prior="+prior);
    }
    var absent=new FocusNotificationLyricsSettings();
    absent.initPrefs();check(data.equals(snapshot)&&removals==0);
  }
  System.out.println("PASS 18 combinations, 36 page entries, 18 missing-row cases, prior choices retained and same UI gating");
 }
}'''
}
def main():
    p=argparse.ArgumentParser()
    p.add_argument('--root',type=Path,default=ROOT)
    p.add_argument('--candidate',type=Path)
    a=p.parse_args();assert a.root,'Specify --root /path/to/HyperCeiler'
    main=a.root/'library/core/src/main'
    source=main/'java/com/sevtinge/hyperceiler'
    target=a.candidate or source/'hooker/systemui/statusbar/FocusNotificationLyricsSettings.java'
    xml=XML.parse(main/'res/xml/system_ui_status_bar_music.xml')
    key='{http://schemas.android.com/apk/res/android}key'
    assert any(e.get(key)==KEY and e.tag=='SwitchPreference' for e in xml.iter())
    helpers=(source/'dashboard/SettingsPreferenceFragment.java').read_text('utf8')
    base=(source/'dashboard/DashboardFragment.java').read_text('utf8')
    methods='\n'.join([extract(helpers,'public boolean hasKey('),extract(helpers,'public boolean cleanKey('),extract(base,'public void setFuncHint(Preference p, int value)')])
    with tempfile.TemporaryDirectory(dir=HERE) as d:
        tmp=Path(d);shutil.copyfile(target,tmp/'FocusNotificationLyricsSettings.java')
        for name,txt in STUBS.items():(tmp/(name+'.java')).write_text(txt.replace('@METHODS@',methods),'utf8')
        env=dict(os.environ,JAVA_TOOL_OPTIONS='-XX:-UsePerfData -Djava.io.tmpdir='+str(tmp))
        subprocess.run(['javac','--release','17','-encoding','UTF-8','-d','.','-sourcepath','none',*(x.name for x in tmp.glob('*.java'))],cwd=d,check=True,env=env)
        return subprocess.run(['java','-cp','.','Run'],cwd=d,env=env).returncode
if __name__=='__main__':sys.exit(main())
