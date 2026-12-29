# SPDX-License-Identifier: AGPL-3.0-or-later
"""离线编译 WidgetBlurOpt 源文件并执行真实颜色回调。仅依赖 Python 3 和 JDK 17 或更新版。"""
from pathlib import Path
from tempfile import TemporaryDirectory
import argparse
import subprocess

BASE = "com.sevtinge.hyperceiler.libhook."
XPOSED = "io.github.lingqiqi5211.ezhooktool.xposed."
DEX = "org.luckypray.dexkit."
TARGET = BASE + "rules.personalassistant.WidgetBlurOpt"
FILE = Path(__file__).resolve().parents[2].joinpath("library/libhook/src/main/java", *TARGET.split(".")).with_suffix(".java")

SOURCES = {
    "android.graphics.Point": """public class Point {
    public int x, y;
    public Point(int x,int y){this.x=x;this.y=y;}
}""",
    "android.view.View": "public record View(android.content.Context getContext) {}",
    "android.content.Context": "public record Context(android.content.res.Resources getResources) {}",
    "android.content.res.Configuration": """public class Configuration {
    public static final int UI_MODE_NIGHT_MASK=48;
    public int uiMode=16;
}""",
    "android.content.res.Resources": """public class Resources {
    public static final class NotFoundException extends RuntimeException {}
    public int missing, offset, calls;
    public final Configuration cfg = new Configuration();
    public Configuration getConfiguration(){return cfg;}
    public int getColor(int id,Object theme){
        calls++;
        if (id==missing) throw new NotFoundException();
        return id+offset;
    }
}""",
    BASE+"R": """public final class R {
    public static class color {
        public static final int pa_widget_blur_color_linear_light=1;
        public static final int pa_widget_blur_color_lab=2;
        public static final int pa_widget_blur_color_src_over=3;
    }
}""",
    BASE+"utils.hookapi.tool.AppsTool": """import android.content.res.Resources;
public class AppsTool {
    public static Resources module;
    public static int reads;
    public static boolean fail;
    public static Resources getModuleRes(android.content.Context c){
        reads++;
        if (fail) throw new Resources.NotFoundException();
        return module;
    }
}""",
    BASE+"base.BaseHook": """import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.dexkit.IDexKit;
public abstract class BaseHook {
    public IMethodHook callback;
    public boolean hasTarget=true;
    protected abstract boolean useDexKit();
    protected abstract boolean initDexKit();
    public abstract void init();
    public void attach(){
        if(!useDexKit() || !initDexKit()) throw new AssertionError();
        init();
    }
    protected java.lang.reflect.Method optionalMember(String k,IDexKit f) {
        if(!hasTarget) return null;
        try {return getClass().getMethod("init");}
        catch(ReflectiveOperationException e){throw new AssertionError(e);}
    }
    protected void hookMethod(java.lang.reflect.Method m,IMethodHook c){callback=c;}
}""",
    XPOSED+"common.HookParam": "public record HookParam(Object[] getArgs) {}",
    XPOSED+"java.IMethodHook": "public interface IMethodHook {void before("+XPOSED+"common.HookParam param);}",
    BASE+"utils.hookapi.dexkit.IDexKit": "public interface IDexKit {"+DEX+"result.base.BaseData dexkit("+DEX+"DexKitBridge b) throws ReflectiveOperationException;}",
    DEX+"DexKitBridge": """public class DexKitBridge {
    public DexKitBridge findMethod(org.luckypray.dexkit.query.FindMethod f){return this;}
    public org.luckypray.dexkit.result.MethodData singleOrNull(){return null;}
}""",
    DEX+"result.base.BaseData": "public class BaseData {}",
    DEX+"result.MethodData": "public class MethodData extends org.luckypray.dexkit.result.base.BaseData {}",
    DEX+"query.FindMethod": """public class FindMethod {
    public static FindMethod create(){return new FindMethod();}
    public FindMethod matcher(Object m){return this;}
}""",
    DEX+"query.enums.StringMatchType": "public enum StringMatchType {StartsWith}",
    DEX+"query.matchers.MethodMatcher": """public class MethodMatcher {
    public static MethodMatcher create(){return new MethodMatcher();}
    public MethodMatcher declaredClass(ClassMatcher c){return this;}
    public MethodMatcher usingStrings(String s){return this;}
    public MethodMatcher paramTypes(Class<?>... t){return this;}
}""",
    DEX+"query.matchers.ClassMatcher": """public class ClassMatcher {
    public static ClassMatcher create(){return new ClassMatcher();}
    public ClassMatcher className(String s,Object t){return this;}
}""",
    "tests.Blur": """import java.util.*;
import android.content.Context;
import android.content.res.Resources;
import android.view.View;
import android.graphics.Point;
import com.sevtinge.hyperceiler.libhook.rules.personalassistant.WidgetBlurOpt;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public final class Blur {
    static void check(boolean yes){if(!yes) throw new AssertionError();}
    static final Resources host=new Resources();
    static final View view=new View(new Context(host));
    static final WidgetBlurOpt rule=new WidgetBlurOpt();
    static void before(Object... a){rule.callback.before(new HookParam(a));}
    static ArrayList<Point> input(){
        return new ArrayList<>(List.of(new Point(1,100),new Point(2,106),new Point(3,3)));
    }
    static void result(int offset){
        var list=input();
        before(view,list);
        for(int i=0;i<3;i++){
            check(list.get(i).x==offset+i+1 && list.get(i).y==input().get(i).y);
        }
    }
    public static void main(String[] args){
        var unsupported=new WidgetBlurOpt();
        unsupported.hasTarget=false;
        unsupported.attach();
        check(unsupported.callback==null);
        rule.attach();
        before((Object[])null);
        before(view);
        before(null,input());
        before(new View(null),input());
        before(new View(new Context(null)),input());
        before(view,List.of());
        before(view,Arrays.asList(new Point(1,100),null,new Point(3,3)));
        for(int i=0;i<3;i++){
            var invalid=input();
            invalid.get(i).y++;
            before(view,invalid);
            check(invalid.get(i).y==input().get(i).y+1);
            for(int j=0;j<3;j++)check(invalid.get(j).x==j+1);
        }
        check(AppsTool.reads==0);
        result(0);
        var module=new Resources();
        AppsTool.module=module;
        module.offset=100;
        // 三个位置分别缺色，均须整组保留原样。不能缓存失败或把半套新色写入宿主。
        for(int i=1;i<=3;i++){
            module.missing=i;
            result(0);
        }
        check(module.calls==6);
        module.missing=0;
        AppsTool.fail=true;
        result(0);
        AppsTool.fail=false;
        result(100);
        check(module.calls==9 && AppsTool.reads==6);
        host.cfg.uiMode=17;
        result(100);
        check(module.calls==9 && AppsTool.reads==6);
        host.cfg.uiMode=32;
        module.missing=2;
        module.offset=200;
        result(0);
        check(module.calls==11 && AppsTool.reads==7);
        module.missing=0;
        result(200);
        result(200);
        check(module.calls==14 && AppsTool.reads==8);
        host.cfg.uiMode=16;
        module.offset=300;
        result(300);
        check(module.calls==17 && AppsTool.reads==9);
        System.out.println("小部件配色回归通过，已核对格式、缺色回退、恢复重试及昼夜缓存。");
    }
}""",
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=FILE)
    args = parser.parse_args()
    with TemporaryDirectory() as temp:
        root = Path(temp)
        files = [args.source.resolve()]
        for name, code in SOURCES.items():
            location = root.joinpath(*name.split(".")).with_suffix(".java")
            location.parent.mkdir(parents=True, exist_ok=True)
            location.write_text("package " + name.rsplit(".", 1)[0] + ";\n" + code, encoding="utf-8")
            files.append(location)
        subprocess.run(["javac", "--release", "17", "-encoding", "UTF-8", "-d", root, *files], check=True)
        subprocess.run(["java", "-cp", root, "tests.Blur"], check=True)


if __name__ == "__main__":
    main()
