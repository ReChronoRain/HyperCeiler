#!/usr/bin/env python3
"""Exercise CarWith phone-map selection callbacks without Android or any installed apps.

Run with Python 3 and JDK 17+ from any directory. The default expectations cover
the fixed behavior. --expect-legacy is only for reproducing the original bug on
an unmodified checkout. --source-root can point to another source tree.

The mock resolver provides exactly two local Java fixture methods. Package
availability is a boolean supplied by each case. This tests the actual menu
filter and target-argument callback, not firmware symbol resolution.
"""

import argparse
import subprocess
import tempfile
from pathlib import Path


# Each fixture becomes its own temporary Java compilation unit.
FIXTURES = {
    "Context.java": """\
package android.content;
public abstract class Context {
    public abstract android.content.pm.PackageManager getPackageManager();
}
""",
    "ContextWrapper.java": """\
package android.content;
public class ContextWrapper extends Context {
    public ContextWrapper(Context unused) {}
    public android.content.pm.PackageManager getPackageManager() { throw new AssertionError(); }
}
""",
    "PackageManager.java": """\
package android.content.pm;
public abstract class PackageManager {
    public static class NameNotFoundException extends Exception {}
    public abstract ApplicationInfo getApplicationInfo(String name, int flags) throws NameNotFoundException;
}
""",
    "ApplicationInfo.java": """\
package android.content.pm;
public class ApplicationInfo {}
""",
    "IsolatedCatalog.java": """\
package fixtures.phone;
import android.content.pm.*;
final class IsolatedCatalog extends PackageManager {
    int calls;
    String expected;
    boolean installed;
    @Override public ApplicationInfo getApplicationInfo(String name, int flags) throws NameNotFoundException {
        if (!name.equals(expected) || flags != 0) throw new AssertionError();
        calls++;
        if (!installed) throw new NameNotFoundException();
        return new ApplicationInfo();
    }
}
""",
    "AddExperienceApps.java": """\
package com.sevtinge.hyperceiler.libhook.rules.carlink;
public final class AddExperienceApps {}
""",
    "BaseHook.java": """\
package com.sevtinge.hyperceiler.libhook.base;
import java.util.*;
import java.util.function.Function;
import java.lang.reflect.*;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import fixtures.phone.Suite.*;
/** Registers exactly two fixture callbacks. No runtime installation or platform access. */
public abstract class BaseHook {
    protected static final String TAG="isolated";
    public static final Map<String,IMethodHook> callbacks=new HashMap<>();
    public abstract void init();
    protected abstract boolean useDexKit();
    protected abstract boolean initDexKit();
    public final void configure(){if(!useDexKit()||!initDexKit())throw new AssertionError();}
    public static final class One<T>{
        public T singleOrNull(){throw new AssertionError();}
    }
    public static final class Bridge{
        public One<Class<?>> findClass(Object o){throw new AssertionError();}
        public One<Method> findMethod(Object o){throw new AssertionError();}
    }
    @SuppressWarnings("unchecked")
    protected final <T> T requiredMember(String name,Function<Bridge,T> unused){
        try{return (T)switch(name){
            case "RecentAppUtilClass" -> Model.class;
            case "StartActivity" -> Model.class.getMethod("launch",android.content.Context.class,int.class,int.class,String.class,int.class,int.class,int.class);
            default -> throw new AssertionError();
        };}catch(Exception e){throw new AssertionError();}
    }
    protected static Method findMethodExactIfExists(Class<?> c,String name,Class<?>...types){
        if(c!=Model.class)throw new AssertionError();
        try{return c.getMethod(name,types);}catch(Exception e){throw new AssertionError();}
    }
    protected static void hookMethod(Method m,IMethodHook handler){
        if(m.getDeclaringClass()!=Model.class||callbacks.put(m.getName(),handler)!=null)throw new AssertionError();
    }
}
""",
    "BaseLoad.java": """\
package com.sevtinge.hyperceiler.libhook.base;
import com.sevtinge.hyperceiler.libhook.rules.carlink.*;
public abstract class BaseLoad{
    public abstract void onPackageLoaded();
    public static int disabled=0,enabled=0;
    protected final void initHook(Object v,boolean yes){
        if(v instanceof AddExperienceApps&&!yes)return;
        if(!(v instanceof PreferPhoneMap h))throw new AssertionError();
        if(yes){enabled++;h.configure();h.init();}else disabled++;
    }
}
""",
    "ClassMatcher.java": """\
package org.luckypray.dexkit.query.matchers;
public final class ClassMatcher{
        public static ClassMatcher create(){return new ClassMatcher();}
        public ClassMatcher usingStrings(String s){return this;}
        public ClassMatcher returnType(Class<?> c){return this;}
        public ClassMatcher paramCount(int n){return this;}
    }
""",
    "FindClass.java": """\
package org.luckypray.dexkit.query;
public final class FindClass{
        public static FindClass create(){return new FindClass();}
        public FindClass matcher(Object v){return this;}
    }
""",
    "FindMethod.java": """\
package org.luckypray.dexkit.query;
public final class FindMethod{
        public static FindMethod create(){return new FindMethod();}
        public FindMethod matcher(Object v){return this;}
    }
""",
    "HookBase.java": """\
package com.hchen.database;
public @interface HookBase {String targetPackage();}
""",
    "HookParam.java": """\
package io.github.lingqiqi5211.ezhooktool.xposed.common;
public final class HookParam{
    public final Object[] args;
    public final Object target;
    private Object result;
    public int writes=0;
    public HookParam(Object o,Object initial,Object...a){target=o;result=initial;args=a;}
    public Object getThisObject(){return target;}
    public Object[] getArgs(){return args;}
    public Object getResult(){return result;}
    public void setResult(Object v){result=v;writes++;}
}
""",
    "IMethodHook.java": """\
package io.github.lingqiqi5211.ezhooktool.xposed.java;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public interface IMethodHook {
    default void before(HookParam p){throw new AssertionError();}
    default void after(HookParam p){throw new AssertionError();}
}
""",
    "MethodMatcher.java": """\
package org.luckypray.dexkit.query.matchers;
public final class MethodMatcher{
        public static MethodMatcher create(){return new MethodMatcher();}
        public MethodMatcher usingStrings(String... s){return this;}
        public MethodMatcher returnType(Class<?> c){return this;}
        public MethodMatcher paramCount(int n){return this;}
    }
""",
    "PrefsBridge.java": """\
package com.sevtinge.hyperceiler.common.utils;
import java.util.*;
public final class PrefsBridge {
    public static boolean active;
    public static boolean getBoolean(String k,boolean def) {
        if(def)throw new AssertionError();
        if(k.equals("prefs_key_carlink_experience_apps_enable"))return false;
        if(k.equals("prefs_key_carlink_prefer_phone_map"))return active;
        throw new AssertionError();
    }
}
""",
    "XposedLog.java": """\
package com.sevtinge.hyperceiler.common.log;
public final class XposedLog {
    public static int warnings;
    public static void d(String s,String text){}
    public static void w(String s,String text){warnings++;}
    public static void w(String s,String text,Throwable t){throw new AssertionError();}
}
""",
    "Suite.java": """\
package fixtures.phone;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import java.util.*;
import com.sevtinge.hyperceiler.libhook.base.*;
import com.sevtinge.hyperceiler.libhook.app.Carlink;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.callbacks;

public final class Suite {
    public static void main(String[] args) {
        System.out.println(new Suite().execute());
    }
    static String phase="start";
    static final String OTHER="fixtures.phone.sample";
    static final String[][] names={
        {"com.autonavi.amapauto","com.autonavi.minimap"},
        {"com.baidu.mapauto","com.baidu.BaiduMap"},
        {"com.baidu.naviauto","com.baidu.BaiduMap"},
        {"com.tencent.wecarnavi","com.tencent.map"}
    };
    public static final class Model{
        public List<String> f(Context c){throw new AssertionError();}
        public void launch(Context c,int a,int b,String k,int i,int j,int l){throw new AssertionError();}
    }
    static void need(boolean b){if(!b)throw new AssertionError(phase);}
    final IsolatedCatalog catalog=new IsolatedCatalog();
    final Context context=new ContextWrapper(null){
        @Override public PackageManager getPackageManager(){return catalog;}
    };
    List<?> filter(Object...items){
        var source=new ArrayList<>(Arrays.asList(items));
        var p=new HookParam(null,source,context);callbacks.get("f").after(p);
        need(source.equals(Arrays.asList(items)));
        need(p.writes <= 1);
        if (source.equals(p.getResult())) {
            need(p.writes == 0 && p.getResult() == source);
        }
        return (List<?>)p.getResult();
    }
    String target(String in){
        var p=new HookParam(null,null,context,4,5,in,6,7,8);
        callbacks.get("launch").before(p);
        need(p.writes==0&&p.args[0]==context&&Integer.valueOf(4).equals(p.args[1])&&Integer.valueOf(8).equals(p.args[6]));
        return (String)p.args[3];
    }
    public String execute(){
        phase="gate";var host=new Carlink();host.onPackageLoaded();
        need(BaseLoad.disabled==1&&BaseLoad.enabled==0&&callbacks.isEmpty());
        PrefsBridge.active=true;host.onPackageLoaded();
        need(BaseLoad.disabled==1&&BaseLoad.enabled==1&&callbacks.keySet().equals(Set.of("f","launch")));
        int empty=0,duals=0,redirects=0,missing=0;
        for(String[] pair:names){
            String car=pair[0],phone=pair[1];
            phase="available";catalog.expected=phone;catalog.installed=true;
            need(filter(OTHER,car,phone).equals(List.of(OTHER,phone)));duals++;
            need(target(car).equals(phone));redirects++;
            need(target(phone).equals(phone)&&target(OTHER).equals(OTHER));
            phase="single";var left=filter(car);
            if(left.isEmpty())empty++;else need(left.equals(List.of(car)));
            phase="unavailable";catalog.installed=false;
            need(filter(car,OTHER).equals(List.of(car,OTHER))&&target(car).equals(car));missing++;
            need(filter(car,phone).equals(List.of(car,phone)));
        }
        phase="mixed";String car=names[0][0],phone=names[0][1];
        catalog.installed=true;catalog.expected=phone;
        var mixed=filter(OTHER,car);int lost=mixed.contains(car)?0:1;need(mixed.contains(OTHER));
        Object marker=new Object();
        var shape=filter(OTHER,marker,null);int dropped=3-shape.size();
        need((dropped==0&&shape.get(1)==marker&&shape.get(2)==null)||dropped==2);
        var seq=filter(car,phone,marker);
        int incompatible=seq.equals(List.of(car,phone,marker))?0:1;
        need(incompatible==0||seq.equals(List.of(phone)));
        // Both car variants share one phone package. Repeat both the first car
        // and the phone entry, and retain the original order of other routes.
        phase="duplicates";
        String first=names[1][0], second=names[2][0], shared=names[1][1];
        catalog.expected=shared;
        String tail="fixtures.phone.tail";
        Object[] duplicated={OTHER,first,second,shared,first,tail,shared};
        var available=List.of(OTHER,shared,tail,shared);
        int before=catalog.calls;
        need(filter(duplicated).equals(available));
        int positive=catalog.calls-before;
        // Separate calls may give different installation results. False must
        // be memoized too, but no cached answer may escape the current query.
        catalog.installed=false;
        before=catalog.calls;
        need(filter(duplicated).equals(Arrays.asList(duplicated)));
        int negative=catalog.calls-before;
        catalog.installed=true;
        before=catalog.calls;
        need(filter(duplicated).equals(available));
        int again=catalog.calls-before;
        return "ok "+duals+" "+redirects+" "+missing+" "+empty+" "+lost+" "+dropped+" "+incompatible\n            +" "+positive+" "+negative+" "+again;
    }
}
""",
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-root", type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument("--expect-legacy", action="store_true")
    options = parser.parse_args()
    sources = options.source_root.resolve() / "library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook"
    production = [sources / "app/Carlink.java", sources / "rules/carlink/PreferPhoneMap.java"]
    with tempfile.TemporaryDirectory(prefix="phone-map-") as temp:
        work = Path(temp)
        for name, data in FIXTURES.items():
            (work / name).write_text(data, encoding="utf-8")
        subprocess.run(
            ["javac", "--release", "17", "-encoding", "UTF-8", "-d", work, *production, *FIXTURES],
            cwd=work,
            check=True,
            timeout=45,
        )
        result = subprocess.check_output(
            ["java", "-cp", work, "fixtures.phone.Suite"], cwd=work, text=True, timeout=20
        ).strip()
    # The first three groups must preserve valid paired choices, argument
    # redirects and missing-app fallback across all four known package pairs.
    # Then count unintended removals and shape corruption, followed by\n    # three package-query counts for the same list (available, absent, available).
    expected = "ok 4 4 4 4 1 2 1 3 3 3" if options.expect_legacy else "ok 4 4 4 0 0 0 0 1 1 1"
    if result != expected:
        raise AssertionError(f"Phone-map callbacks returned {result!r}, expected {expected!r}")
    print("Phone-map callbacks passed", result)


if __name__ == "__main__":
    main()
