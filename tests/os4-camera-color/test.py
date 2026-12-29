"""JDK 17+ check of actual camera color hook, independent of Android and camera hardware.

Run from the repository with python tests/os4-camera-color/test.py.
CheckColorTargets.java verifies the actual APK call sites separately.
"""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
SRC = ROOT/"library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/camera/CustomCameraColor.java"
FRAGMENT = ROOT/"library/core/src/main/java/com/sevtinge/hyperceiler/hooker/CameraNewFragment.java"
DEX = "org.luckypray.dexkit."
HC = "com.sevtinge.hyperceiler."
HOOK = HC+"libhook."
EZ = "io.github.lingqiqi5211.ezhooktool.xposed."
SOURCES = {
    "android.graphics.Canvas": "public class Canvas {}",
    DEX+"result.base.BaseData": "public class BaseData {}",
    DEX+"result.FieldData": "public class FieldData extends org.luckypray.dexkit.result.base.BaseData {}",
    DEX+"result.MethodData": "public class MethodData extends org.luckypray.dexkit.result.base.BaseData {}",
    DEX+"query.FindField": """
public class FindField {
    public static FindField create(){return new FindField();}
    public FindField matcher(Object matcher){return this;}
}""",
    DEX+"query.FindMethod": """
public class FindMethod {
    public static FindMethod create(){return new FindMethod();}
    public FindMethod matcher(Object matcher){return this;}
}""",
    DEX+"query.matchers.MethodMatcher": """
public class MethodMatcher {
    public static MethodMatcher create(){return new MethodMatcher();}
    public MethodMatcher declaredClass(String name){return this;}
    public MethodMatcher name(String name){return this;}
    public MethodMatcher paramTypes(Class<?>... types){return this;}
    public MethodMatcher returnType(Class<?> type){return this;}
    public MethodMatcher modifiers(int mods){return this;}
    public MethodMatcher paramCount(int count){return this;}
    public MethodMatcher addCaller(MethodMatcher spec){return this;}
}""",
    DEX+"query.matchers.FieldMatcher": """
public class FieldMatcher {
    public static FieldMatcher create(){return new FieldMatcher();}
    public FieldMatcher declaredClass(Class<?> type){return this;}
    public FieldMatcher type(Class<?> type){return this;}
}""",
    DEX+"DexKitBridge": """
public class DexKitBridge {
    public record Found<T>(T value){public T singleOrNull(){return value;}}
    public Found<org.luckypray.dexkit.result.MethodData> findMethod(Object query){return new Found<>(null);}
    public Found<org.luckypray.dexkit.result.FieldData> findField(Object query){return new Found<>(null);}
}""",
    HOOK+"utils.hookapi.dexkit.IDexKit": """
public interface IDexKit {
    org.luckypray.dexkit.result.base.BaseData dexkit(org.luckypray.dexkit.DexKitBridge bridge)
        throws ReflectiveOperationException;
}""",
    HC+"common.utils.PrefsBridge": """
public class PrefsBridge {
    public static int color,reads;
    public static int getInt(String key,int fallback){
        if(!key.equals("camera_custom_theme_color_picker")||fallback!=-2025677)throw new AssertionError(key);
        reads++;return color;
    }
}""",
    EZ+"common.HookParam": """
public class HookParam {
    public boolean skipped,failed;
    public Object result;
    public int writes;
    public boolean isSkipped(){return skipped;}
    public boolean getHasThrowable(){return failed;}
    public Object getResult(){return result;}
    public void setResult(Object color){result=color;writes++;}
}""",
    EZ+"java.IMethodHook": """
public interface IMethodHook {
    default void after(io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam param){}
}""",
    HOOK+"base.BaseHook": """
import com.sevtinge.hyperceiler.libhook.utils.hookapi.dexkit.IDexKit;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import java.lang.reflect.Method;
@SuppressWarnings("unchecked")
public abstract class BaseHook {
    public static boolean modern;
    public static int oldColor;
    public static IMethodHook installed;
    protected abstract boolean initDexKit();
    protected abstract boolean useDexKit();
    public abstract void init();
    public void install(){if(useDexKit()&&initDexKit())init();}
    public static int tint(){return oldColor;}
    private static Method getter(){
        try{return BaseHook.class.getMethod("tint");}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    public <T>T optionalMember(String name,IDexKit finder){
        if(!name.equals("CameraUiTintGetterV1"))throw new AssertionError(name);
        return modern?(T)getter():null;
    }
    public <T>T requiredMember(String name,IDexKit finder){
        if(modern)throw new AssertionError("Attempted legacy field search");
        if(name.equals("CameraColorGetter"))return (T)getter();
        if(!name.equals("CameraColor"))throw new AssertionError(name);
        try{return (T)BaseHook.class.getField("oldColor");}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    public static void hookMethod(Method method,IMethodHook callback){
        if(!modern||!method.equals(getter())||installed!=null)throw new AssertionError();
        installed=callback;
    }
    public static void setStaticIntField(Class<?> owner,String field,int value){
        if(modern||owner!=BaseHook.class||!field.equals("oldColor"))throw new AssertionError();
        oldColor=value;
    }
}""",
    "test.ColorTest": """
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.rules.camera.CustomCameraColor;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.*;
public class ColorTest {
    static int checks;
    static void run(int code, Object input, boolean skip,boolean error,boolean change){
        HookParam p=new HookParam();
        p.result=input;p.skipped=skip;p.failed=error;
        installed.after(p);
        if(p.writes!=(change?1:0)||!java.util.Objects.equals(p.result,change?Integer.valueOf(code):input))
            throw new AssertionError("Callback");
        checks++;
    }
    public static void main(String[]args){
        for(int color:new int[]{0xff112233,0x00808080,0,-2025677}){
            installed=null;modern=true;oldColor=42;
            PrefsBridge.color=color;PrefsBridge.reads=0;
            new CustomCameraColor().install();
            run(color,73,false,false,true);
            run(color,73,true,false,false);
            run(color,73,false,true,false);
            run(color,null,false,false,false);
            run(color,"unsupported",false,false,false);
            run(color,98,false,false,true);
            if(PrefsBridge.reads!=1||oldColor!=42)throw new AssertionError("Draw-time preference read");
            modern=false;installed=null;
            new CustomCameraColor().install();
            if(oldColor!=color||installed!=null||PrefsBridge.reads!=2)throw new AssertionError("Legacy path");
            checks++;
        }
        System.out.println("PASS "+checks+" color checks (callback, exceptional returns, legacy field)");
    }
}"""}

with tempfile.TemporaryDirectory() as tmp:
    files = []
    for name, code in SOURCES.items():
        prefix, simple = name.rsplit(".", 1)
        f = Path(tmp)/(simple+".java")
        f.write_text("package "+prefix+";\n"+code, encoding="utf-8")
        files.append(f)
    subprocess.run(["javac", "--release", "17", "-encoding", "UTF-8", "-d", tmp, SRC, *files], check=True)
    subprocess.run(["java", "-cp", tmp, "test.ColorTest"], check=True)
ui = "".join(FRAGMENT.read_text(encoding="utf8").split())
assert "rule(mThemeColor,APP_HINT_SUPPORTED,APP_MATCH_OUT_OF_RANGE,atMost(620000000),range(660005705,660005705),range(670006204,670006204))" in ui
print("PASS old range and two exact OS4 versions in the preference rule")
