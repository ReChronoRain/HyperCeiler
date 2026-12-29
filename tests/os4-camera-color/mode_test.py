"""JDK 17+, run 'python tests/os4-camera-color/mode_test.py' or pass CameraAccentTrace.java."""
from pathlib import Path
from tempfile import TemporaryDirectory
import os, subprocess, sys
HERE=Path(__file__).resolve().parent
LIB="com.sevtinge.hyperceiler.libhook"
HOOK="io.github.lingqiqi5211.ezhooktool.xposed"
src=Path(sys.argv[1]) if len(sys.argv)>1 else HERE.parents[1]/'library/libhook/src/main/java'/Path(*LIB.split('.'))/'rules/camera/CameraAccentTrace.java'
sources={
    LIB+".BuildConfig":"public final class BuildConfig {public static boolean DEBUG=true;}",
    "android.app.Application":"public class Application {public static String name; public static String getProcessName(){return name;}}",
    "android.graphics.Rect":"public class Rect {}",
    "android.util.Log":"""
public class Log {
    public static final java.util.List<String> events=new java.util.ArrayList<>();
    public static int i(String tag,String event){
        if(!tag.equals("HCTargetPath")||!event.matches("(ACCENT|MODE67_(THEME|FIXED|ALT)|MODE66_(THEME|FIXED))_(A|B|OTHER)"))
            throw new AssertionError();
        events.add(event);return 1;
    }
}""",
    "android.view.ViewParent":"public interface ViewParent {}",
    "android.view.View":"""
public class View {
    public ViewParent parent;
    public ViewParent getParent(){return parent;}
    public float alpha=1;
    public float getAlpha(){return alpha;}
    public int id=1;
    public int getId(){return id;}
}""",
    "android.widget.TextView":"""
import android.view.View;
public class TextView extends View {
    public boolean attached=true,shown=true,focus=true,visible=true,selected,activated;
    public int color,reads;
    public boolean isShown(){return shown;}
    public boolean isAttachedToWindow(){return attached;}
    public boolean hasWindowFocus(){return focus;}
    public boolean getGlobalVisibleRect(android.graphics.Rect rect){return visible;}
    public boolean isSelected(){return selected;}
    public boolean isActivated(){return activated;}
    public int getCurrentTextColor(){reads++;return color;}
    public TextView getResources(){return this;}
    public String getResourceEntryName(int id){return id==1?"mode_select_view":"unknown";}
    public TextView getContext(){return this;}
    public TextView getPackageManager(){return this;}
    public TextView getPackageInfo(String pkg,int flags){
        if(!"com.android.camera".equals(pkg)||flags!=0)throw new AssertionError();
        return this;
    }
    public long getLongVersionCode(){return Long.getLong("camera");}
    public final java.util.List<Runnable> queue=new java.util.ArrayList<>();
    public boolean postDelayed(Runnable r,long ms){
        if(ms!=(queue.size()+1)*1000)throw new AssertionError();
        return queue.add(r);
    }
    public void drain(){queue.forEach(Runnable::run);queue.clear();}
}""",
    HOOK+".common.HookParam":"""
public class HookParam {
    public boolean skipped,failed;
    public Object owner;
    public Object[] args;
    public boolean isSkipped(){return skipped;}
    public boolean getHasThrowable(){return failed;}
    public Object getThisObject(){return owner;}
    public Object[] getArgs(){return args;}
}""",
    HOOK+".java.IMethodHook":"public interface IMethodHook {void after("+HOOK+".common.HookParam param);}",
    LIB+".base.BaseHook":"""
import java.util.*;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
public class BaseHook {
    public static final Map<String,IMethodHook> hooks=new HashMap<>();
    public static int probes;
    public static Class<?> findClassIfExists(String n){
        probes++;
        try{return Class.forName(n);}catch(Exception e){return null;}
    }
    public static void hookMethod(java.lang.reflect.Method m,IMethodHook callback){
        hooks.put(m.getDeclaringClass().getName(),callback);
    }
    public static void findAndHookMethod(Class<?> c,String name,Object... args) {
        if(!"setActivated".equals(name)||args[0]!=boolean.class)throw new AssertionError();
        hooks.put("old",(IMethodHook)args[1]);
    }
}""",
    "com.android.camera.ui.ModeSelectView":"public class ModeSelectView extends android.view.View implements android.view.ViewParent {}",
    "com.android.camera.ui.ColorActivateTextView":"public class ColorActivateTextView extends android.widget.TextView {}",
    "com.android.camera.ui.StrokeAdaptiveTextView":"public class StrokeAdaptiveTextView extends android.widget.TextView {}",
    "com.xiaomi.camera.ui.widget.StrokeAdaptiveTextView":"public class StrokeAdaptiveTextView extends android.widget.TextView {}",
    "com.xiaomi.camera.main.ui.view.ModeSelectView":"""
public class ModeSelectView extends android.view.View implements android.view.ViewParent {
    public void m(boolean selected, com.xiaomi.camera.ui.widget.StrokeAdaptiveTextView t){}
}""",
    "test.Main":"""
import android.widget.TextView;
import android.util.Log;
import android.app.Application;
import com.android.camera.ui.ModeSelectView;
import com.sevtinge.hyperceiler.libhook.BuildConfig;
import com.sevtinge.hyperceiler.libhook.rules.camera.CameraAccentTrace;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public class Main {
    static void check(boolean x){if(!x)throw new AssertionError();}
    static final String alt="com.xiaomi.camera.main.ui.view.ModeSelectView";
    static void run(String key,String expected,int kind) {
        TextView v=key.equals(alt)? new com.xiaomi.camera.ui.widget.StrokeAdaptiveTextView():
           key.equals("old")?new com.android.camera.ui.ColorActivateTextView():new com.android.camera.ui.StrokeAdaptiveTextView();
        v.parent=key.equals(alt)?new com.xiaomi.camera.main.ui.view.ModeSelectView():new ModeSelectView();
        v.selected=!key.equals("old");v.activated=key.equals("old");v.color=0xff18cea4;
        HookParam p=new HookParam();p.owner=key.equals("old")?v:v.parent;
        p.args=key.equals(alt)?new Object[]{true,v}:new Object[]{true,false,false,v};
        if(kind==1)p.skipped=true;
        if(kind==2)p.failed=true;
        if(kind==3)p.args=new Object[0];
        Log.events.clear();
        BaseHook.hooks.get(key).after(p);
        if(kind==4)v.selected=false;
        if(kind==5)v.parent=null;
        if(kind==6)v.focus=false;
        if(kind==7)v.shown=false;
        if(kind==8)v.alpha=0;
        if(kind==9)v.visible=false;
        if(kind==10)v.attached=false;
        if(kind==11)((android.view.View)v.parent).id=99;
        if(kind==12)((android.view.View)v.parent).alpha=0;
        if(kind==13)v.color=0xff7134ef;
        if(kind==14)v.color=0x7faabbcc;
        if(kind==15)v.activated=false;
        v.drain();
        check(v.reads==(expected==null?0:3));
        check(Log.events.equals(expected==null?java.util.List.of():java.util.Collections.nCopies(3,expected)));
    }
    public static void main(String[]args){
        Application.name="com.android.camera";BuildConfig.DEBUG=false;CameraAccentTrace.install();
        BuildConfig.DEBUG=true;Application.name="com.android.camera:remote";CameraAccentTrace.install();
        check(BaseHook.probes==0);
        Application.name="com.android.camera";CameraAccentTrace.install();
        check(BaseHook.hooks.size()==6);
        String[] keys={"t9.z","C9.d0",alt,"p9.D","y9.w"};
        String[] routes={"MODE67_THEME","MODE67_FIXED","MODE67_ALT","MODE66_THEME","MODE66_FIXED"};
        for(int i=0;i<keys.length;i++){
            CameraAccentTrace.install();
            boolean ok=Long.getLong("camera")==((i<=2)?670006204L:660005705L);
            run(keys[i],ok?routes[i]+"_A":null,0);
            run(keys[i],ok?routes[i]+"_B":null,13);
            run(keys[i],ok?routes[i]+"_OTHER":null,14);
        }
        String id=Long.getLong("camera")==670006204L?"t9.z":"p9.D";
        // Fresh counters for each delayed invalidation.
        for(int n=1;n<=12;n++){CameraAccentTrace.install();run(id,null,n);}
        CameraAccentTrace.install();
        for(int n=0;n<13;n++)run(id,n>=12||Long.getLong("camera")==660005706L?null:(id.equals("t9.z")?"MODE67_THEME_A":"MODE66_THEME_A"),0);
        run("old","ACCENT_A",0);run("old",null,15);
        System.out.println("PASS mode visibility, legacy, branch, color, delayed invalidation "+Long.getLong("camera"));
    }
}"""
}
for owner,method,kind in (("t9.z","w","android.widget.TextView"),("C9.d0","w","android.widget.TextView"),("p9.D","k","com.android.camera.ui.StrokeAdaptiveTextView"),("y9.w","k","com.android.camera.ui.StrokeAdaptiveTextView")):
    sources[owner]="public class "+owner.split('.')[-1]+" { public void "+method+"(boolean a,boolean b,boolean c,"+kind+" value){} }"
with TemporaryDirectory() as tmp:
    files=[]
    for name,text in sources.items():
        key,short=name.rsplit('.',1)
        f=Path(tmp)/(name.replace('.','/')+'.java')
        f.parent.mkdir(parents=True,exist_ok=True)
        f.write_text('package '+key+';\n'+text,encoding='utf8');files.append(f)
    subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',tmp,src,*files],check=True)
    for code in [670006204,660005705,660005706]:
        subprocess.run(['java','-Dcamera='+str(code),'-cp',tmp,'test.Main'],check=True)
