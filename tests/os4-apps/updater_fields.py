# SPDX-License-Identifier: AGPL-3.0-or-later
"""Compile both updater entry points against small UI/route fakes. JDK 17+."""
from pathlib import Path
import re
import subprocess
import tempfile
import xml.etree.ElementTree as ET

LIB = Path(__file__).resolve().parents[2] / 'library'
CORE = LIB / 'core/src/main'
UI = CORE / 'java/com/sevtinge/hyperceiler/hooker/UpdaterFragment.java'
APP = LIB / 'libhook/src/main/java/com/sevtinge/hyperceiler/libhook/app/Updater.java'
KEYS = ['updater_enable_miui_version', 'updater_version_mode',
        'various_updater_big_version', 'various_updater_xms_version']


def compile_unit(file):
    return re.sub(r'^(?:package |import |@HookBase).*$', '', file.read_text('utf8'), flags=re.M)


STUB = r"""
import java.util.*;

@interface NonNull {}
class R { static class xml { static int updater=1; } }
class Preference {
    interface OnPreferenceChangeListener { boolean onPreferenceChange(Preference p, Object v); }
    OnPreferenceChangeListener listener;
    boolean visible=true;
    String dependency="prefs_key_updater_enable_miui_version";
    void setOnPreferenceChangeListener(OnPreferenceChangeListener l){listener=l;}
    void setVisible(boolean v){visible=v;}
    void setDependency(String v){dependency=v;}
    boolean change(Object v){return listener==null||listener.onPreferenceChange(this,v);}
}
class EditTextPreference extends Preference {}
class SwitchPreference extends Preference {
    boolean checked;
    boolean isChecked(){return checked;}
}
class DropDownPreference extends Preference {
    String value="1";
    String getValue(){return value;}
}
class DashboardFragment {
    final SwitchPreference master = new SwitchPreference();
    final DropDownPreference mode = new DropDownPreference();
    final EditTextPreference big=new EditTextPreference(), patch=new EditTextPreference();
    int getPreferenceScreenResId(){return 0;}
    void initPrefs(){}
    @SuppressWarnings("unchecked")
    <T extends Preference> T findPreference(String k){
        return (T)switch(k){
            case "prefs_key_updater_enable_miui_version" -> master;
            case "prefs_key_updater_version_mode" -> mode;
            case "prefs_key_various_updater_big_version" -> big;
            case "prefs_key_various_updater_xms_version" -> patch;
            default -> throw new AssertionError(k);
        };
    }
    void toggle(boolean v){
        if(!master.change(v))throw new AssertionError();
        master.checked=v;
        for(var f:List.of(big,patch))if(f.dependency!=null)f.setVisible(v);
    }
    void select(String v){
        if(!mode.change(v))throw new AssertionError();
        mode.value=v;
    }
    void verify(){
        boolean expected=master.checked && "2".equals(mode.value);
        if(big.visible!=expected||patch.visible!=expected)throw new AssertionError("fields");
    }
}
class BaseLoad {
    Set<String> active=new HashSet<>();
    void onPackageLoaded(){}
    void initHook(Object o,boolean enabled){
        if(enabled && !active.add(o.getClass().getName()))throw new AssertionError("duplicate");
    }
}
class VersionCodeModify {}
class VabUpdate {}
class AutoUpdateDialog { static final AutoUpdateDialog INSTANCE=new AutoUpdateDialog(); }
class AndroidVersionCode { static final AndroidVersionCode INSTANCE=new AndroidVersionCode(); }
class DeviceModify { static final DeviceModify INSTANCE=new DeviceModify(); }
class VersionCodeNew { static final VersionCodeNew INSTANCE=new VersionCodeNew(); }
class TextUtils { static boolean isEmpty(String s){return s==null||s.isEmpty();} }
class PrefsBridge {
    static int bits,reads,mode;
    static boolean getBoolean(String key){
        return switch(key){
            case "updater_enable_miui_version" -> (bits&1)!=0;
            case "updater_fuck_vab" -> (bits&2)!=0;
            case "updater_diable_dialog" -> (bits&4)!=0;
            default -> throw new AssertionError(key);
        };
    }
    static int getStringAsInt(String key,int fallback){
        if(!key.equals("updater_version_mode")&&!key.equals("prefs_key_updater_version_mode"))
            throw new AssertionError(key);
        reads++;return mode;
    }
    static String getString(String key,String fallback){
        int bit=switch(key){
            case "various_updater_miui_version" -> 8;
            case "various_updater_android_version" -> 16;
            case "updater_device" -> 32;
            default -> throw new AssertionError(key);
        };
        return (bits&bit)!=0?"sample":fallback;
    }
}
class Check {
    public static void main(String[] args){
        boolean baseline=args.length>0;
        int cases=0, off=0;
        for(int k=0;k<64;k++)for(int m=1;m<=2;m++){
            PrefsBridge.bits=k;PrefsBridge.mode=m;
            int before=PrefsBridge.reads;
            var hook=new Updater();hook.onPackageLoaded();
            if((k&1)==0)off+=PrefsBridge.reads-before;
            Set<String> expected=new HashSet<>();
            if((k&2)!=0)expected.add("VabUpdate");
            if((k&4)!=0)expected.add("AutoUpdateDialog");
            if((k&1)!=0){
                if(m==2)expected.add("VersionCodeNew");
                else if((k&8)!=0)expected.add("VersionCodeModify");
                if((k&16)!=0)expected.add("AndroidVersionCode");
                if((k&32)!=0)expected.add("DeviceModify");
            }
            if(!expected.equals(hook.active))throw new AssertionError("route");
            cases++;
        }
        int routes=PrefsBridge.reads;
        for(int i=0;i<128;i++){
            var page=new UpdaterFragment();
            PrefsBridge.mode=i%2+1;page.mode.value=""+PrefsBridge.mode;
            page.master.checked=(i&2)!=0;
            page.initPrefs();
            if(baseline)continue;
            page.verify();
            for(String mode:List.of("1","2","1","2")){
                page.toggle(true);page.verify();
                page.select(mode);page.verify();
                page.toggle(false);page.verify();
            }
            if(page.mode.change(null)||page.mode.change("")||page.mode.change(2)
                ||page.mode.change("invalid")||page.mode.change("3"))throw new AssertionError("invalid mode");
            page.verify();
        }
        int pages=PrefsBridge.reads-routes;
        if(!baseline&&(pages!=0||off!=0||routes!=64))throw new AssertionError("mode reads");
        System.out.println("PASS routes="+cases+" mode reads="+routes+" off="+off+" page reads="+pages);
    }
}
"""


def run(ui=UI, app=APP, baseline=False):
    xml = ET.parse(CORE / 'res/xml/updater.xml')
    a = '{http://schemas.android.com/apk/res/android}'
    nodes = {p.get(a+'key'): p for p in xml.iter() if a+'key' in p.attrib}
    for key in KEYS[1:]:
        assert nodes['prefs_key_'+key].get(a+'dependency') == 'prefs_key_'+KEYS[0]
    with tempfile.TemporaryDirectory() as work:
        d = Path(work)
        for src in (ui, app):
            (d / src.name).write_text(compile_unit(src), 'utf8')
        (d / 'Check.java').write_text(STUB, 'utf8')
        subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8', 'Check.java',
                        'UpdaterFragment.java', 'Updater.java'], cwd=d, check=True)
        subprocess.run(['java', '-cp', '.', 'Check'] + (['before'] if baseline else []),
                       cwd=d, check=True)


if __name__ == '__main__':
    run()
