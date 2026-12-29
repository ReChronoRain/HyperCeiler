#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Compile the real help fragment against synthetic resources, JDK 17+, no APK required.

python3 tests/os4-apps/support_version.py [path/to/SupportVersionFragment.java]
Pass --baseline with the previous implementation to reproduce its parsing errors.
"""
from pathlib import Path
import argparse
import subprocess
import tempfile

STUBS = {
    "android/os/Build.java": """
package android.os;
public class Build { public static class VERSION { public static int SDK_INT=37; } }
""",
    "androidx/preference/Preference.java": """
package androidx.preference;
public class Preference {
    public boolean visible=true;
    public String text;
    public void setVisible(boolean b) { visible=b; }
    public void setSummary(CharSequence s) { text=s.toString(); }
}
""",
    "com/sevtinge/hyperceiler/prefs/LayoutPreference.java": """
package com.sevtinge.hyperceiler.prefs;
public class LayoutPreference extends androidx.preference.Preference {}
""",
    "com/sevtinge/hyperceiler/libhook/utils/api/DeviceHelper.java": r"""
package com.sevtinge.hyperceiler.libhook.utils.api;
public class DeviceHelper {
    public static class System {
        public static final int SUPPORT_FULL=2, SUPPORT_PARTIAL=1, SUPPORT_NOT=0;
        public static int status=1, mask, calls;
        public static String build;
        public static String getSystemVersionIncremental() { return build; }
        public static int getSupportStatus() { return status; }
        public static String getVersionListText(int group) {
            calls++;
            return (mask & (1<<group))==0 ? "" : "  • Group "+group+"\n  • End "+group;
        }
    }
}
""",
    "com/sevtinge/hyperceiler/core/R.java": """
package com.sevtinge.hyperceiler.core;
public class R {
    public static class string {
        public static final int help=0, help_current_system_version=1, help_full_support_desc=2,
            help_partial_support_desc=3, help_not_support_desc=4;
    }
}
""",
    "com/sevtinge/hyperceiler/R.java": """
package com.sevtinge.hyperceiler;
public class R { public static class xml { public static final int prefs_help_support_version=11; } }
""",
    "com/sevtinge/hyperceiler/dashboard/SettingsPreferenceFragment.java": """
package com.sevtinge.hyperceiler.dashboard;
import androidx.preference.Preference;
public abstract class SettingsPreferenceFragment {
    public final java.util.Map<String,Preference> items = new java.util.HashMap<>();
    public abstract int getPreferenceScreenResId();
    public abstract void initPrefs();
    public void setTitle(int res) { if (res!=0) throw new AssertionError(); }
    @SuppressWarnings("unchecked")
    public <T extends Preference> T findPreference(String key) { return (T)items.get(key); }
    public String getString(int id) { return new String[]{"Help","Current","Full","Partial","None"}[id]; }
}
""",
    "Test.java": r"""
import android.os.Build;
import androidx.preference.Preference;
import com.sevtinge.hyperceiler.home.helper.SupportVersionFragment;
import com.sevtinge.hyperceiler.prefs.LayoutPreference;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.*;

public class Test {
    static final String[] KEYS={"not","partial","full","help"};
    static String key(int i) {return "prefs_key_textview_"+KEYS[i]+"_support_version";}
    static SupportVersionFragment screen(int present){
        var f=new SupportVersionFragment();
        for(int i=0;i<4;i++) if((present&(1<<i))!=0) f.items.put(key(i),i==3?new Preference():new LayoutPreference());
        return f;
    }
    static void check(boolean ok) {if (!ok)throw new AssertionError();}
    static String row(SupportVersionFragment f){return f.items.get(key(3)).text;}
    static void verify(SupportVersionFragment f,int selected){
        for(int i=0;i<3;i++) if(f.items.get(key(i))!=null)
            check(f.items.get(key(i)).visible==(i==selected));
    }
    public static void main(String[] args)throws Exception{
        if(args.length==1){
            for (String shortValue:new String[]{"","4"}){
                build=shortValue;
                try {screen(15).initPrefs();throw new AssertionError("expected legacy short version crash");}
                catch(StringIndexOutOfBoundsException expected){}
            }
            build="V14.0";var legacy=screen(15);legacy.initPrefs();
            check(row(legacy).equals("Current\nAndroid 17 - HyperOS 4.0"));
            System.out.println("BASELINE: reproduced empty and one-character crash plus unprefixed truncation");
            return;
        }
        String[][] versions={{null,""},{"",""},{"  ",""},{"OS",""},{"OS  ",""},{"4","4"},{"O","O"},
            {"14","14"},{"OS4","4"},{"V14.0","V14.0"},{"4.0.2.0.X","4.0.2.0.X"},{"  OS4.0.2.0.X  ","4.0.2.0.X"},
            {"OS4.0.2.0.XNBCNXM","4.0.2.0.XNBCNXM"}};
        int tested=0;
        for (int[] pair:new int[][]{{34,34},{35,15},{36,16},{37,17},{38,38}})for(String[] version:versions){
            Build.VERSION.SDK_INT=pair[0]; build=version[0];
            for(mask=0;mask<8;mask++)for(status=-1;status<=3;status++){
                var f=screen(15);calls=0;f.initPrefs();
                check(f.getPreferenceScreenResId()==11 && calls==3);verify(f,status);
                String expected="Current\nAndroid "+pair[1]+(version[1].isEmpty()?"":" - HyperOS "+version[1]);
                if((mask&4)!=0)expected+="\n\nFull\n  • Group 2\n  • End 2";
                if((mask&2)!=0)expected+="\n\nPartial\n  • Group 1\n  • End 1";
                if((mask&1)!=0)expected+="\n\nNone\n  • Group 0\n  • End 0";
                check(expected.equals(row(f)));tested++;
            }
        }
        var change=SupportVersionFragment.class.getDeclaredMethod("updateCards",int.class);
        change.setAccessible(true);
        status=1;mask=7;
        for(int bits=0;bits<16;bits++){
            var f=screen(bits);calls=0;f.initPrefs();verify(f,1);
            boolean hasSummary=(bits&8)!=0;
            String text=hasSummary?row(f):null;
            for(int sample:new int[]{2,0,1,2,0,-1,1}){
                change.invoke(f,sample);verify(f,sample);check(status==1);
                check(calls==(hasSummary?3:0));if(hasSummary)check(text.equals(row(f)));
                tested++;
            }
        }
        System.out.println("PASS "+tested+" version summaries, Android mappings, groups and repeated display-only transitions");
    }
}
"""
}


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, nargs="?")
    parser.add_argument("--baseline", action="store_true")
    args=parser.parse_args()
    root=Path(__file__).resolve().parents[2]
    source=args.source or root/"app/src/main/java/com/sevtinge/hyperceiler/home/helper/SupportVersionFragment.java"
    with tempfile.TemporaryDirectory() as work:
        path=Path(work)
        for relative,text in STUBS.items():
            file=path/relative
            file.parent.mkdir(parents=True,exist_ok=True)
            file.write_text(text,encoding="utf-8")
        (path/"SupportVersionFragment.java").write_bytes(source.read_bytes())
        subprocess.run(["javac","--release","17","-encoding","UTF-8","-d",path,*path.rglob("*.java")],check=True,cwd=path)
        subprocess.run(["java","-cp",path,"Test",*(["baseline"] if args.baseline else [])],cwd=path,check=True)


if __name__=="__main__":
    main()
