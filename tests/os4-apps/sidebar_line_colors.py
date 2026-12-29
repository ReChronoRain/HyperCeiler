"""Run the actual SidebarSettings and SidebarLineCustom against isolated Android test doubles.
Requires JDK 17+ and kotlinc or --kotlin-lib GRADLE_HOME/lib. No SDK, device or network.
"""
from pathlib import Path
import argparse, tempfile, os, subprocess
FQ = 'com.sevtinge.hyperceiler.'
STUBS = {
FQ+'utils.ThreadUtils': '''
 public static boolean worker, hold;
 public static Runnable deferred;
 public static int lookups;
 public static void postOnBackgroundThread(Runnable block){
   worker=true;
   try { block.run(); } finally {worker=false;}
 }
 public static void postOnMainThread(Runnable block){
   worker=false;
   if(hold)deferred=block; else block.run();
 }
''',
'android.content.Context': '''
 public android.content.pm.PackageManager getPackageManager(){return new android.content.pm.PackageManager();}
 public String getPackageName(){return pkg;}
 public static String pkg="com.miui.securitycenter";
 public android.content.res.Resources getResources(){return new android.content.res.Resources();}
''',
'android.content.pm.PackageManager': '''
 public static class NameNotFoundException extends Exception {}
 public android.content.res.Resources getResourcesForApplication(String pkg) throws NameNotFoundException{
   if(!com.sevtinge.hyperceiler.utils.ThreadUtils.worker) throw new AssertionError("resource query on UI thread");
   com.sevtinge.hyperceiler.utils.ThreadUtils.lookups++;
   if(!pkg.equals("com.miui.securitycenter")||android.content.res.Resources.missing==9) throw new NameNotFoundException();
   return new android.content.res.Resources();
 }
''',
'android.content.res.Resources': '''
 public static int missing;
 public int getIdentifier(String name,String type,String pkg) {
   if(!pkg.equals("com.miui.securitycenter")||!type.equals("color")) return 0;
   int id=switch(name){case "sidebar_line_color"->1;case "sidebar_line_color_dark"->2;case "sidebar_line_color_light"->3;default->0;};
   return id==missing?0:id;
 }
 public String getResourcePackageName(int id){return missing==4?"android":"com.miui.securitycenter";}
 public int getColor(int id,Object theme){if(missing==5)throw new IllegalArgumentException(); return 0;}
''',
'androidx.preference.Preference': '''
 public boolean visible=true,enabled=true;
 public void setVisible(boolean v){visible=v;}
 public void setEnabled(boolean v){enabled=v;}
''',
'androidx.preference.SwitchPreference':'',
FQ+'dashboard.DashboardFragment': '''
 public java.util.Map<String,androidx.preference.Preference> found=new java.util.HashMap<>();
 public int getPreferenceScreenResId(){return 0;}
 public void initPrefs(){}
 public boolean attached=true;
 public Object screen=new Object();
 public Object getPreferenceScreen(){return screen;}
 public boolean isAdded(){return attached;}
 public android.content.Context requireContext(){return new android.content.Context();}
 @SuppressWarnings("unchecked") public <T extends androidx.preference.Preference> T findPreference(String key){
    return (T)found.computeIfAbsent(key,k->{var p=new androidx.preference.SwitchPreference();
       if(k.endsWith("line_color"))p.enabled=false;
       return p;});
 }
''',
FQ+'core.R':'public static class xml{public static final int security_center_sidebar=42;}',
FQ+'libhook.utils.api.DeviceHelper': '''
 public static class System{public static boolean os4=true; public static boolean isHyperOSVersion(float n){return n==4&&os4;}}
 public static class Miui{public static boolean isPad(){return false;}}
''',
FQ+'common.log.XposedLog': '''
 public static void i(String t,String pkg,String msg){}
 public static void e(String t,String pkg,String msg,Throwable error){throw new AssertionError(error);}
''',
FQ+'common.utils.PrefsBridge': '''
 public static java.util.Map<String,Integer> selected=java.util.Map.of();
 public static int getInt(String key,int d){return selected.getOrDefault(key,d);}
''',
FQ+'libhook.base.BaseHook': '''
 public final String TAG="Sidebar";
 public void init(){}
 public static java.util.Map<String,Integer> values=new java.util.HashMap<>(), ids=new java.util.HashMap<>();
 public static void setObjectReplacement(String pkg,String type,String name,Object argb){
    if(!pkg.equals("com.miui.securitycenter")||!type.equals("color"))throw new AssertionError();
    values.put(name,(Integer)argb);
 }
 public static void setResReplacement(String pkg,String type,String name,int id){ids.put(name,id);}
 public interface ContextConsumer{void accept(android.content.Context context);}
 public static void runOnApplicationAttach(ContextConsumer c){c.accept(new android.content.Context());}
'''
}
TEST = '''
import java.util.Map;
import com.sevtinge.hyperceiler.utils.ThreadUtils;
import android.content.res.Resources;
import android.content.Context;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper;
import com.sevtinge.hyperceiler.hooker.securitycenter.SidebarSettings;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.SidebarLineCustom;
class Verify {
 static final String BASE="sidebar_line_color", P="security_center_"+BASE;
 static void check(boolean good){if(!good)throw new AssertionError();}
 static void sample(int missing, boolean modern, boolean wrongPackage) {
    Context.pkg=wrongPackage?"other":"com.miui.securitycenter";
    Resources.missing=missing; DeviceHelper.System.os4=modern;
    BaseHook.values.clear();BaseHook.ids.clear();
    ThreadUtils.lookups=0;
    SidebarSettings page=new SidebarSettings();page.initPrefs();
    check(ThreadUtils.lookups==(modern?1:0));
    SidebarLineCustom.INSTANCE.init();
    if(modern){
       for(String suffix:new String[]{"","_default","_dark","_light"}){
          var p=page.found.get("prefs_key_"+P+suffix);
          check(p!=null&&p.visible==(missing==0)&&p.enabled==(missing==0||!suffix.isEmpty()));
       }
       check(BaseHook.ids.isEmpty());
       if(missing!=0||wrongPackage)check(BaseHook.values.isEmpty());
       else check(BaseHook.values.equals(Map.of(
         BASE,PrefsBridge.getInt(P+"_default",-1294740525),
         BASE+"_dark",PrefsBridge.getInt(P+"_dark",-6842473),
         BASE+"_light",PrefsBridge.getInt(P+"_light",-872415232))));
    }else{
       check(BaseHook.values.isEmpty());
       check(BaseHook.ids.equals(Map.of(BASE,-1294740525,BASE+"_dark",-872415232,BASE+"_light",-6842473)));
    }
    check(!page.found.get("prefs_key_security_center_unlock_pad_sidebar").visible);
 }
 public static void main(String[] args){
   sample(0,false,false);
   sample(0,true,false);
   sample(0,true,true);
   for(int i=1;i<=5;i++) sample(i,true,false);
   PrefsBridge.selected=Map.of(P+"_default",0x00123456,P+"_dark",0xff81fedc,P+"_light",0x7f112233);
   sample(0,true,false);
   Resources.missing=9;
   SidebarSettings page=new SidebarSettings();page.initPrefs();
   check(!page.found.get("prefs_key_"+P).visible);
   ThreadUtils.hold=true;
   Resources.missing=0;
   for(int i=0;i<2;i++){
       var stale=new SidebarSettings();
       stale.initPrefs();
       if(i==0)stale.attached=false;else stale.screen=new Object();
       ThreadUtils.deferred.run();
       check(!stale.found.containsKey("prefs_key_"+P));
   }
   System.out.println("PASS sidebar resources, compatibility, dark/light ARGB, missing package, single background lookup, detached and replaced screens");
   System.out.println("PASS legacy and OS4 UI, 3 missing colors, foreign resources, bad values, wrong host, missing package, defaults, custom ARGB");
 }
}
'''
def main():
    parser=argparse.ArgumentParser()
    parser.add_argument('--root',type=Path,default=Path(__file__).resolve().parents[2])
    parser.add_argument('--kotlin-lib',type=Path)
    opts=parser.parse_args()
    java=opts.root/'library/core/src/main/java/com/sevtinge/hyperceiler/hooker/securitycenter/SidebarSettings.java'
    kt=opts.root/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/securitycenter/SidebarLineCustom.kt'
    with tempfile.TemporaryDirectory() as tmp:
        d=Path(tmp);out=d/'classes';out.mkdir()
        for name,body in STUBS.items():
            pkg,cls=name.rsplit('.',1)
            parent=' extends Preference' if cls=='SwitchPreference' else ''
            (d/(cls+'.java')).write_text(f'package {pkg};public class {cls}{parent}'+'{'+body+'}',encoding='utf8')
        def run(*args):subprocess.run(args,check=True)
        run('javac','-encoding','UTF-8','-d',out,*d.glob('*.java'))
        jar=d/'app.jar'
        cp=[str(out),str(jar)]
        if opts.kotlin_lib:
            lib=opts.kotlin_lib.resolve()
            compiler=['java','-cp',str(lib/'*'),'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect']
            cp.append(str(next(lib.glob('kotlin-stdlib-[0-9]*.jar'))))
        else:compiler=[os.environ.get('KOTLINC','kotlinc'),'-include-runtime']
        run(*compiler,'-classpath',os.pathsep.join(x for x in cp if x!=str(jar)),kt,'-d',jar)
        (d/'Verify.java').write_text(TEST,encoding='utf8')
        run('javac','-encoding','UTF-8','-classpath',os.pathsep.join(cp),'-d',out,java,d/'Verify.java')
        run('java','-cp',os.pathsep.join(cp),'Verify')
if __name__=='__main__':main()
