"""Run the compiled BlackLeica callback on the JVM with local hook and camera stand-ins.

Requires javac and java matching the class file version. This tests the conditional
color change after target resolution. CheckLeicaTargets.java checks the APK separately.
"""
from pathlib import Path
import argparse
import os
import subprocess
import tempfile
prefix="io.github.lingqiqi5211.ezhooktool.xposed."
lib="com.sevtinge.hyperceiler.libhook."
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("classes", type=Path, help="directory or JAR containing compiled BlackLeica*.class")
classes = parser.parse_args().classes.resolve()
files={prefix+'common.HookParam': """
public class HookParam {
    public boolean skipped, throwable;
    public Object result = true;
    public int writes;
    public boolean isSkipped(){ return skipped; }
    public boolean getHasThrowable(){ return throwable; }
    public Object getResult(){ return result; }
    public void setResult(Object value){ result=value; ++writes; }
}""",
prefix+'java.IMethodHook': """
public interface IMethodHook {
    default void after(io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam p){}
}""",
'io.github.libxposed.api.XposedInterface': 'public interface XposedInterface { interface HookHandle {} }',
lib+'utils.hookapi.dexkit.IDexKit': 'public interface IDexKit {}',
lib+'base.BaseHook': """
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import io.github.libxposed.api.XposedInterface;
public class BaseHook {
   public static IMethodHook handler;
   public static int errors=0;
   protected void debugCallbackError(String title, Throwable t){ errors++; }
   public static XposedInterface.HookHandle hookMethod(java.lang.reflect.Method method, IMethodHook callback) {
      if (!method.getName().equals("isWhite") || handler != null) throw new AssertionError();
      handler = callback;
      return null;
   }
}""",
'probe.CameraTest': """
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.rules.camera.BlackLeica;
public class CameraTest {
    public static String selected;
    public static boolean isWhite(){ return true; }
    public static String mode(){
        if ("error".equals(selected)) throw new IllegalStateException();
        return selected;
    }
    static void check(String type,boolean white,boolean skipped,boolean throwable,boolean write){
        selected=type;
        HookParam param=new HookParam();
        param.result=white;
        param.skipped=skipped;
        param.throwable=throwable;
        BaseHook.handler.after(param);
        if (param.writes!=(write?1:0) || !param.result.equals(write?false:white)) throw new AssertionError(String.valueOf(type));
    }
    static void bind(BlackLeica hook, String field, String method) throws Exception{
        var target=BlackLeica.class.getDeclaredField(field);
        target.setAccessible(true);
        target.set(hook, CameraTest.class.getDeclaredMethod(method));
    }
    public static void main(String[] args) throws Exception{
        var hook=new BlackLeica();
        bind(hook,"mIsWhiteBackground","isWhite");
        bind(hook,"mWatermarkType","mode");
        hook.init();
        check("watermark_leica",true,false,false,true);
        check("watermark_leica",false,false,false,false);
        check("watermark_film",true,false,false,false);
        check("watermark_leica_100th",true,false,false,false);
        check("watermark_off",true,false,false,false);
        check(null,true,false,false,false);
        check("watermark_leica",true,true,false,false);
        check("watermark_leica",true,false,true,false);
        check("error",true,false,false,false);
        check("watermark_leica",true,false,false,true);
        if (BaseHook.errors!=1) throw new AssertionError(BaseHook.errors);
        System.out.println("PASS 10 callback checks");
    }
}"""}
with tempfile.TemporaryDirectory() as folder:
    paths=[]
    for name,source in files.items():
        path=Path(folder)/(name.split('.')[-1]+'.java')
        path.write_text('package '+name.rsplit('.',1)[0]+';\n'+source)
        paths.append(str(path))
    cp = os.pathsep.join((folder, str(classes)))
    subprocess.run(['javac','-classpath',cp,'-d',folder,*paths],check=True)
    subprocess.run(['java','-classpath',cp,'probe.CameraTest'],check=True)
