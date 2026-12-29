"""Compile the real hook with JVM fakes. Run with Python 3.10+ and a JDK 17+.

    python tests/os4-camera-brightness/test.py

Pass the path to MaxScreenBrightness.java to test a separate checkout.
No Android runtime, camera, installed application or brightness setting is used.
"""
from pathlib import Path
import argparse
import subprocess
import tempfile

HOOK = 'com.sevtinge.hyperceiler.libhook.'
EZ = 'io.github.lingqiqi5211.ezhooktool.xposed.'
DEX = 'org.luckypray.dexkit.'
ROOT = Path(__file__).resolve().parents[2]
TARGET = ROOT/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/camera/MaxScreenBrightness.java'

FILES = {
    'android.content.Context': 'public class Context {}',
    'android.os.Bundle': 'public class Bundle {}',
    'android.view.WindowManager': """
public interface WindowManager {
    class LayoutParams {
        public static final float BRIGHTNESS_OVERRIDE_FULL=1f;
        public float screenBrightness=-1f;
        public int flags=42;
    }
}""",
    'android.view.Window': """
import android.content.Context;
public class Window {
    public WindowManager.LayoutParams attrs=new WindowManager.LayoutParams();
    private final Context context;
    public int writes;
    public Window(Context c){context=c;}
    public Context getContext(){return context;}
    public WindowManager.LayoutParams getAttributes(){return attrs;}
    public void setAttributes(WindowManager.LayoutParams a){attrs=a; writes++;}
}""",
    'android.app.Activity': """
import android.view.Window;
public class Activity extends android.content.Context {
    public Window window=new Window(this);
    public boolean finishing,destroyed;
    public Window getWindow(){return window;}
    public boolean isFinishing(){return finishing;}
    public boolean isDestroyed(){return destroyed;}
    protected void onCreate(android.os.Bundle arg){}
    protected void onStart(){}
    protected void onRestart(){}
    protected void onResume(){}
}""",
    EZ+'common.HookParam': """
public class HookParam {
    Object host;
    Object[] args;
    public boolean skipped,thrown;
    public HookParam(Object obj,Object... values){host=obj;args=values;}
    public Object getThisObject(){return host;}
    public Object[] getArgs(){return args;}
    public boolean isSkipped(){return skipped;}
    public boolean getHasThrowable(){return thrown;}
}""",
    EZ+'java.IMethodHook': """
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public interface IMethodHook {
    default void before(HookParam p){}
    default void after(HookParam p){}
}""",
    DEX+'query.matchers.MethodMatcher': """
public class MethodMatcher {
    public static MethodMatcher create(){return new MethodMatcher();}
    public MethodMatcher usingNumbers(Number... n){return this;}
    public MethodMatcher paramTypes(Class<?>... types){return this;}
}""",
    DEX+'query.FindMethod': """
public class FindMethod {
    public static FindMethod create(){return new FindMethod();}
    public FindMethod matcher(org.luckypray.dexkit.query.matchers.MethodMatcher matcher){return this;}
}""",
    DEX+'result.base.BaseData': 'public class BaseData {}',
    DEX+'result.MethodData': 'public class MethodData extends org.luckypray.dexkit.result.base.BaseData {}',
    DEX+'DexKitBridge': """
import org.luckypray.dexkit.result.MethodData;
public class DexKitBridge {
    public DexKitBridge findMethod(org.luckypray.dexkit.query.FindMethod q){return this;}
    public MethodData singleOrNull(){return null;}
    public MethodData singleOrThrow(java.util.function.Supplier<Exception> ex){return null;}
}""",
    HOOK+'utils.hookapi.dexkit.IDexKit': """
public interface IDexKit {
    org.luckypray.dexkit.result.base.BaseData dexkit(org.luckypray.dexkit.DexKitBridge b)
        throws ReflectiveOperationException;
}""",
    'com.sevtinge.hyperceiler.common.log.XposedLog': """
public class XposedLog { public static void d(Object... args){} }""",
    HOOK+'base.BaseHook': """
import java.util.*;
import java.lang.reflect.Method;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.dexkit.IDexKit;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
public abstract class BaseHook {
    public static Class<?> camera,legacy;
    public static Method halo;
    public static int errors;
    public static final Map<Method,IMethodHook> handlers=new HashMap<>();
    protected final String TAG="test";
    protected boolean useDexKit(){return false;}
    protected boolean initDexKit(){return true;}
    public abstract void init();
    public void initialize(){if(!useDexKit()||initDexKit())init();}
    protected String getPackageName(){return "com.android.camera";}
    public static Class<?> findClassIfExists(String name){
        return switch(name){
            case "com.android.camera.Camera" -> camera;
            case "com.android.camera.ActivityBase" -> legacy;
            default -> throw new AssertionError(name);
        };
    }
    protected static void debugCallbackError(String where,Throwable cause){errors++;}
    @SuppressWarnings("unchecked")
    protected <T>T optionalMember(String name,IDexKit finder){return (T)halo;}
    protected <T>T requiredMember(String name,IDexKit finder){
        if(halo==null)throw new IllegalStateException();
        return optionalMember(name,finder);
    }
    public static void hookMethod(Method m,IMethodHook h){
        if(handlers.put(m,h)!=null)throw new AssertionError("Duplicate "+m);
    }
    public static void findAndHookMethod(String name,String method,Object... args){
        Class<?> c=findClassIfExists(name);
        if(c!=null)findAndHookMethod(c,method,args);
    }
    public static void findAndHookMethod(Class<?> c,String method,Object... args){
        try {
            Class<?>[] types=Arrays.copyOf(args,args.length-1,Class[].class);
            hookMethod(c.getDeclaredMethod(method,types),(IMethodHook)args[args.length-1]);
        } catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    public static Object callMethod(Object o,String name,Object... args){
        try{return o.getClass().getMethod(name).invoke(o);}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
}""",
    'com.android.camera.CameraTest': """
import android.app.Activity;
import android.os.Bundle;
import android.view.Window;
import android.view.WindowManager.LayoutParams;
import java.lang.reflect.Method;
import com.sevtinge.hyperceiler.libhook.rules.camera.MaxScreenBrightness;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.*;

public class CameraTest {
    public static class a extends Activity {
        protected void onCreate(Bundle b){}
        protected void onStart(){}
        protected void onStart(int ignored){}
        protected void onRestart(){}
        protected void onResume(){}
    }
    public static class Camera extends a {}
    public static class OneShotCamera extends Camera {}
    public static class Other extends a {}
    public static class Incomplete extends Activity {protected void onResume(){}}
    public static class Unknown extends Incomplete {}
    public static class ActivityBase extends Activity {
        protected void onCreate(Bundle b){}
        protected void onStart(){}
        protected void onRestart(){}
        protected void onResume(){}
    }
    public static class LegacyCamera extends ActivityBase {}
    public static class Fragment {
        public Activity activity;
        public Activity getActivity(){return activity;}
        public void fill(int value){}
    }
    public static class WrongMatch {public void fill(int value){}}
    public static class Throws extends Fragment {
        @Override public Activity getActivity(){throw new IllegalStateException();}
    }
    static int checks;
    static void check(boolean value,String where){
        if(!value)throw new AssertionError(where);
        checks++;
    }
    static void init(Class<?> c,Class<?> base,Method h) {
        camera=c;legacy=base;halo=h;handlers.clear();
        new MaxScreenBrightness().initialize();
    }
    static Method resume(Class<?> c)throws Exception{return c.getDeclaredMethod("onResume");}
    static void lifecycle(Class<?> c,Activity host)throws Exception{
        for(var m:new Method[]{c.getDeclaredMethod("onCreate",Bundle.class),
                c.getDeclaredMethod("onStart"),c.getDeclaredMethod("onRestart"),resume(c)}){
            var h=handlers.get(m);
            check(h!=null,"No lifecycle hook for "+m);
            var w=host.window;
            w.attrs.screenBrightness=-1;
            int old=w.writes;
            h.after(new HookParam(host));
            h.after(new HookParam(host));
            check(w.attrs.screenBrightness==1 && w.attrs.flags==42 && w.writes==old+1,"brightness");
        }
    }
    static void window(Window w,boolean changed)throws Exception{
        var fields=new LayoutParams();
        var h=handlers.get(Window.class.getDeclaredMethod("setAttributes",LayoutParams.class));
        h.before(new HookParam(w,fields));
        check(fields.screenBrightness==(changed?1:-1) && fields.flags==42,"window scope");
        h.before(new HookParam(w,(Object)null));
    }
    public static void main(String[] args)throws Exception{
        Method fill=Fragment.class.getDeclaredMethod("fill",int.class);
        init(Camera.class,null,fill);
        var host=new Camera();
        lifecycle(a.class,host);
        check(handlers.size()==6,"exact methods");
        lifecycle(a.class,new OneShotCamera());
        window(host.window,true);
        window(new Window(host),false);
        window(new Other().window,false);
        window(new Activity().window,false);
        var resume=handlers.get(resume(a.class));
        var other=new Other();
        resume.after(new HookParam(other));
        check(other.window.writes==0,"sibling");
        var stale=new Camera();
        stale.finishing=true;
        resume.after(new HookParam(stale));
        window(stale.window,false);
        stale.finishing=false;stale.destroyed=true;
        resume.after(new HookParam(stale));
        window(stale.window,false);
        check(stale.window.writes==0,"dead");
        stale.destroyed=false;
        HookParam s=new HookParam(stale);
        s.skipped=true;resume.after(s);
        s.skipped=false;s.thrown=true;resume.after(s);
        check(stale.window.writes==0,"skip");
        stale.window.attrs=null;
        resume.after(new HookParam(stale));
        stale.window=null;
        resume.after(new HookParam(stale));
        var haloHook=handlers.get(fill);
        var f=new Fragment();
        haloHook.after(new HookParam(f));
        f.activity=other;haloHook.after(new HookParam(f));
        check(other.window.writes==0,"fragment outside camera");
        f.activity=new Camera();haloHook.after(new HookParam(f));
        check(f.activity.window.writes==1,"attached");
        haloHook.after(new HookParam(new Throws()));
        check(errors==1,"bad getter");
        init(Camera.class,null,null);
        lifecycle(a.class,new Camera());
        check(handlers.size()==5,"optional halo");
        init(Camera.class,null,WrongMatch.class.getDeclaredMethod("fill",int.class));
        check(handlers.size()==5,"bad halo");
        init(LegacyCamera.class,ActivityBase.class,fill);
        lifecycle(ActivityBase.class,new LegacyCamera());
        init(null,ActivityBase.class,null);
        lifecycle(ActivityBase.class,new ActivityBase());
        for(Class<?> c:new Class<?>[]{Unknown.class,Activity.class,null,Object.class}){
            init(c,null,fill);check(handlers.isEmpty(),"unverified class");
        }
        System.out.println("PASS "+checks+" camera brightness checks");
    }
}"""}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", nargs="?", type=Path, default=TARGET)
    target = parser.parse_args().source.resolve(strict=True)
    with tempfile.TemporaryDirectory() as tmp:
        paths = []
        for name, content in FILES.items():
            prefix, simple = name.rsplit('.', 1)
            path = Path(tmp)/(simple + '.java')
            path.write_text(f'package {prefix};\n{content}', encoding='utf8')
            paths.append(str(path))
        subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8',
                        '-d', tmp, str(target), *paths], check=True)
        subprocess.run(['java', '-cp', tmp, 'com.android.camera.CameraTest'], check=True)


if __name__ == '__main__':
    main()
