# SPDX-License-Identifier: AGPL-3.0-or-later
"""Offline JVM regression for RedirectBgmRecognition. No Android framework or real intents."""
from pathlib import Path
from tempfile import TemporaryDirectory
import argparse
import subprocess

ROOT = Path(__file__).resolve().parents[2]
PKG = "com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar"
REL = Path("library/libhook/src/main/java", *PKG.split("."), "RedirectBgmRecognition.java")
BASE = "com.sevtinge.hyperceiler.libhook.base.BaseHook"
HOOK = "io.github.lingqiqi5211.ezhooktool.xposed."
LOG = "com.sevtinge.hyperceiler.common.log.XposedLog"
PREF = "com.sevtinge.hyperceiler.common.utils.PrefsBridge"

SOURCES = {
    "android.app.Instrumentation": "public class Instrumentation {}",
    "android.text.TextUtils": """public class TextUtils {
    public static boolean isEmpty(CharSequence s){return s==null || s.length()==0;}
}""",
    "android.net.Uri": """public record Uri(java.net.URI uri) {
    public static Uri parse(String input){return new Uri(java.net.URI.create(input));}
    public String getHost(){return uri.getHost();}
    public String getScheme(){return uri.getScheme();}
    public String toString(){return uri.toString();}
}""",
    "android.content.ComponentName": """public record ComponentName(String component) {
    public static ComponentName unflattenFromString(String value){
        int slash = value.indexOf('/');
        return slash<0 || slash == value.length()-1 ? null : new ComponentName(value);
    }
    public String flattenToShortString(){return component;}
}""",
    "android.content.Intent": """import android.net.Uri;
public class Intent {
    public static final int FLAG_ACTIVITY_NEW_TASK = 0x10000000;
    public static final String ACTION_VIEW = "android.intent.action.VIEW";
    private Uri data;
    private String action;
    private ComponentName component;
    private int flags;
    public Intent() {}
    public Intent(String act, String url) {
        action=act;
        data=url==null ? null : Uri.parse(url);
    }
    public String getAction(){return action;}
    public Uri getData(){return data;}
    public Intent addFlags(int bits){flags|=bits;return this;}
    public int getFlags(){return flags;}
    public Intent setComponent(ComponentName c){component=c;return this;}
    public ComponentName getComponent(){return component;}
}""",
    HOOK+"common.HookParam": "public record HookParam(Object[] getArgs) {}",
    HOOK+"java.IMethodHook": """public abstract class IMethodHook {
    public abstract void before("""+HOOK+"""common.HookParam p);
}""",
    LOG: """import java.util.*;
public class XposedLog {
    public static List<String> lines=new ArrayList<>();
    public static void i(String t,String p,String s){lines.add(t+p+s);}
    public static void w(String t,String p,String s){lines.add(t+p+s);}
}""",
    PREF: """public class PrefsBridge {
    public static String target;
    public static int reads;
    public static String getString(String key,String fallback){
        if(!"security_center_sidebar_bgm_target_activity".equals(key)) throw new AssertionError();
        reads++;
        return target;
    }
}""",
    BASE: """import """+HOOK+"""java.IMethodHook;
import java.util.*;
import java.lang.reflect.Method;
public abstract class BaseHook {
    public static class TestDispatch { public void startActivity(){} public void ignore(){} }
    public static final String TAG="TEST";
    public IMethodHook capture;
    public int methods;
    public abstract void init();
    protected String getPackageName(){return "test";}
    protected List<?> hookAllMethods(Class<?> c,String n,IMethodHook h){
        if(c!=android.app.Instrumentation.class || !"execStartActivity".equals(n)) throw new AssertionError();
        methods|=1;
        capture=h;
        return List.of(h);
    }
    protected ClassLoader getClassLoader(){return getClass().getClassLoader();}
    protected Class<?> findClassIfExists(String n,ClassLoader c){return TestDispatch.class;}
    protected void hookMethod(Method m,IMethodHook h){
        if(!"startActivity".equals(m.getName())) throw new AssertionError();
        methods|=2;
        capture=h;
    }
}""",
    "fixture.Check": """import """+PKG+""".RedirectBgmRecognition;
import """+HOOK+"""common.HookParam;
import """+LOG+""";
import """+PREF+""";
import android.content.Intent;
public class Check {
    private static final String URL="miui-music://radar/fixture?request=URI_CANARY";
    private static final String TARGET="org.example.TARGET_CANARY/.Synthetic";
    private static int checked;
    private static void check(boolean v){
        if(!v) throw new AssertionError("case "+checked);
        checked++;
    }
    public static void main(String[] args) {
        boolean old=args.length>0;
        for(int i=0;i<4;i++){
            XposedLog.lines.clear();
            PrefsBridge.target=TARGET;
            PrefsBridge.reads=0;
            var rule = new RedirectBgmRecognition((i&1)!=0,(i&2)!=0);
            rule.init();
            check(rule.methods==i);
            check(PrefsBridge.reads==(old ? 1 : 0));
            check(XposedLog.lines.size()==1);
            check(XposedLog.lines.get(0).contains("instrumentationHooks="+(i&1)));
            check(XposedLog.lines.get(0).contains("activityTaskManagerHooks="+(i>>1)));
            check(XposedLog.lines.get(0).contains("TARGET_CANARY")==old);
            if(i==0){check(rule.capture==null);continue;}
            XposedLog.lines.clear();
            var unrelated = new Object[]{null, 42, new Intent(), new Intent("other", URL),
                new Intent(Intent.ACTION_VIEW,"https://radar/fixture"),
                new Intent(Intent.ACTION_VIEW,"miui-music://radar.invalid/fixture"),
                new Intent(Intent.ACTION_VIEW,null)};
            int before=PrefsBridge.reads;
            Object[] copy=unrelated.clone();
            rule.capture.before(new HookParam(unrelated));
            check(java.util.Arrays.equals(unrelated,copy));
            check(PrefsBridge.reads==before);
            check(XposedLog.lines.isEmpty());
            Intent req=new Intent(Intent.ACTION_VIEW,URL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|32);
            for(String bad: new String[]{null,"","   ","BAD_CANARY","BAD_CANARY/"}){
                PrefsBridge.target=bad;
                Object[] call={req};
                rule.capture.before(new HookParam(call));
                check(call[0]==req);
            }
            check(PrefsBridge.reads==before+5);
            check(XposedLog.lines.stream().anyMatch(s->s.contains("BAD_CANARY"))==old);
            check(XposedLog.lines.stream().anyMatch(s->s.contains("URI_CANARY"))==old);
            XposedLog.lines.clear();
            PrefsBridge.target="  "+TARGET+"  ";
            for(int bits : new int[]{0, 32, Intent.FLAG_ACTIVITY_NEW_TASK|32}){
                Intent first=new Intent(Intent.ACTION_VIEW,"MIUI-MUSIC://RADAR/a?request=URI_CANARY").addFlags(bits);
                Object[] call={42,null,first,req};
                rule.capture.before(new HookParam(call));
                check(call[0].equals(42)&&call[1]==null&&call[2]!=first&&call[3]==req);
                Intent got=(Intent)call[2];
                check(got.getData()==null&&got.getAction()==null);
                check(got.getFlags()==(bits&Intent.FLAG_ACTIVITY_NEW_TASK));
                check(got.getComponent().flattenToShortString().equals(TARGET));
                check(first.getData()!=null&&first.getFlags()==bits&&first.getComponent()==null);
            }
            check(PrefsBridge.reads==before+8);
            check(XposedLog.lines.stream().anyMatch(s->s.contains("TARGET_CANARY"))==old);
            check(XposedLog.lines.stream().anyMatch(s->s.contains("URI_CANARY"))==old);
        }
        System.out.println("PASS mode="+(old?"baseline":"sanitized")+" checks="+checked);
    }
}""",
}

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("source",type=Path,nargs="?",default=ROOT/REL)
    parser.add_argument("--legacy",action="store_true",help="Verify the pre-fix leak using synthetic strings")
    args=parser.parse_args()
    with TemporaryDirectory() as d:
        tmp=Path(d)
        files=[]
        for name,source in SOURCES.items():
            package,_,cl=name.rpartition(".")
            path=tmp/(cl+".java")
            path.write_text("package "+package+";\n"+source+"\n",encoding="utf-8")
            files.append(path)
        subprocess.run(["javac","--release","17","-encoding","UTF-8","-d",tmp,*files,args.source],check=True)
        subprocess.run(["java","-cp",tmp,"fixture.Check",*(["legacy"] if args.legacy else [])],check=True)

if __name__=="__main__":
    main()
