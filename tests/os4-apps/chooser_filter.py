#!/usr/bin/env python3
"""Run the three actual chooser hooks against deterministic package and resolver doubles (JDK 17+)."""
from pathlib import Path
import subprocess
import tempfile

rules = Path(__file__).resolve().parents[2] / 'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemframework/others'
hc = 'com.sevtinge.hyperceiler.'
ez = 'io.github.lingqiqi5211.ezhooktool.xposed.'
target = hc + 'libhook.rules.systemframework.others'

with tempfile.TemporaryDirectory() as tmp:
    out = Path(tmp)

    def java(name, body):
        package, _, cls = name.rpartition('.')
        (out / (cls + '.java')).write_text('package ' + package + ';\n' + body, encoding='utf-8')

    java('android.content.Intent', """
public class Intent {
    public static final String ACTION_VIEW="view", ACTION_PROCESS_TEXT="text", ACTION_SEND="send",
        ACTION_SENDTO="sendto", ACTION_SEND_MULTIPLE="multiple";
    public String action, type, scheme;
    public boolean skip, broken;
    public Intent(String action){ this.action=action; }
    public String getAction(){ return action; }
    public String getType(){ return type; }
    public String getScheme(){ return scheme; }
    public String getDataString(){ return scheme==null ? null : scheme + ":uri"; }
    public String getData(){ return getDataString(); }
    public boolean getBooleanExtra(String key, boolean def){
        if (broken) throw new IllegalArgumentException();
        return "HyperCeiler".equals(key) && skip;
    }
}""")
    java('android.content.pm.ResolveInfo', """
public class ResolveInfo {
    public static class Activity { public String packageName; }
    public Activity activityInfo = new Activity();
    public ResolveInfo(String name){ activityInfo.packageName = name; }
}""")
    java('android.content.pm.PackageManager', 'public class PackageManager {}')
    java('android.content.Context', """
public class Context {
    public android.content.pm.PackageManager getPackageManager(){ return new android.content.pm.PackageManager(); }
    public Context getResources(){ return this; }
    public int getIdentifier(String name, String type, String pkg){
        return "app2".equals(name) ? 2 : "app1".equals(name) ? 1 : 0;
    }
    public Context getContentResolver(){ return this; }
    public String getType(String data){ throw new AssertionError("provider call"); }
}""")
    java('android.view.View', """
public class View {
    public int clicked, child;
    public View findViewById(int id){ child=id; return this; }
    public boolean performClick(){ clicked=child; return true; }
}""")
    java(ez+'common.HookParam', """
public class HookParam {
    public Object[] args = new Object[9];
    public Object result;
    public boolean skipped, failed;
    public Object[] getArgs(){ return args; }
    public boolean isSkipped(){ return skipped; }
    public boolean getHasThrowable(){ return failed; }
    public Object getThisObject(){ return this; }
    public Object getResult(){ return result; }
    public void setResult(Object value){ result=value; }
}""")
    java(ez+'java.IMethodHook', 'public interface IMethodHook { void after('+ez+'common.HookParam p); }')
    java(hc+'common.utils.PrefsBridge', """
import java.util.*;
public class PrefsBridge {
    public static Set<String> selected=Set.of();
    public static Map<String,Integer> flags=new HashMap<>();
    public static String expected;
    public static int reads;
    public static Set<String> getStringSet(String key, Set<String> def){
        assert key.equals(expected);
        return selected;
    }
    public static int getInt(String key, int def){
        reads++;
        assert key.startsWith(expected+"_");
        return flags.getOrDefault(key,def);
    }
}""")
    java(hc+'libhook.utils.hookapi.tool.AppsTool', """
public class AppsTool {
    public static class MimeType {
        public static final int IMAGE=1,AUDIO=2,VIDEO=4,DOCUMENT=8,ARCHIVE=16,LINK=32,OTHERS=64,ALL=127;
    }
}""")
    java(hc+'libhook.base.BaseHook', """
import android.content.*;
import android.view.View;
import java.lang.reflect.Method;
import java.util.List;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
public abstract class BaseHook {
    public abstract void init();
    public static int calls, exact, fallback;
    public static boolean legacy;
    public static IMethodHook query, run;
    public static Intent original;
    public static View root = new View();
    public static Class<?> findClassIfExists(String cls){ return BaseHook.class; }
    public static List<?> queryIntentActivitiesInternal(Intent a, String b, long c, long d, int e,
            int f, int g, boolean h, boolean i){ throw new AssertionError(); }
    public static Method findMethodExactIfExists(Class<?> cls, String name, Class<?>... types){
        if (legacy) return null;
        try { return cls.getMethod(name,types); }
        catch (Exception e){ throw new AssertionError(e); }
    }
    public static void hookMethod(Method method, IMethodHook callback){ exact++; query=callback; }
    public static void hookAllMethods(Class<?> cls, String name, IMethodHook callback){
        if (name.equals("run")) run=callback;
        else { assert name.equals("queryIntentActivitiesInternal"); fallback++; query=callback; }
    }
    public static Object getObjectField(Object obj, String field){
        return switch (field){
            case "mContext" -> new Context();
            case "mOriginalIntent" -> original;
            case "mAimPackageName" -> "test0";
            case "mRootView" -> root;
            default -> throw new AssertionError(field);
        };
    }
    public static Object callMethod(Object pm, String method, Object... args){
        assert method.equals("getPackageInfoAsUser") && args[2].equals(999);
        calls++;
        return "test0".equals(args[0]) ? pm : null;
    }
}""")
    java(target+'.Check', """
import android.content.Intent;
import android.content.pm.ResolveInfo;
import java.util.*;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.*;
import static com.sevtinge.hyperceiler.common.utils.PrefsBridge.*;

public class Check {
    static HookParam request(Intent intent, String type, List<?> rows){
        HookParam p = new HookParam();
        p.args[0]=intent;
        p.args[1]=type;
        p.result=rows;
        return p;
    }
    static List<?> filter(Intent intent, String type, List<?> rows){
        HookParam p=request(intent,type,rows);
        query.after(p);
        return (List<?>)p.result;
    }
    public static void main(String[] args){
        new CleanOpenMenu().init();
        expected="system_framework_clean_open_apps";
        selected=Set.of("test0","test1|0","test1|999","test2|999");
        List<ResolveInfo> rows=new ArrayList<>();
        for(int i=0; i<200; i++) rows.add(new ResolveInfo("test"+i));
        Intent view=new Intent("view");
        view.type="image/png";
        List<?> result=filter(view,null,rows);
        assert result.size()==199 && result.get(0)==rows.get(0);
        System.out.printf("200 rows -> %d, clone checks=%d, MIME reads=%d%n",result.size(),calls,reads);
        assert calls==1 && reads==3 && exact==1 && fallback==0;
        assert rows.size()==200 && result.get(1)==rows.get(2);
        selected=null;
        assert filter(view,null,rows)==rows;
        selected=Set.of("test0","test1|0","test1|999","test2|999");
        var a=rows.get(0);
        var b=rows.get(1);
        var c=rows.get(2);
        var incomplete=new ResolveInfo(null);
        incomplete.activityInfo=null;
        List<?> mixed=Arrays.asList(a,b,null,incomplete,"other",c,b,a);
        calls=reads=0;
        assert filter(view,null,mixed).equals(Arrays.asList(a,null,incomplete,"other",c,a));
        assert calls==1 && reads==3;
        selected=Set.of();
        assert filter(view,null,mixed)==mixed;
        selected=Set.of("test1");
        var immutable=List.of(b,b);
        flags.put(expected+"_test1|0",1);
        view.type=null;
        view.scheme="content";
        assert filter(view,null,immutable)==immutable && filter(view,"invalid",immutable)==immutable;
        assert filter(view,"audio/wav",immutable)==immutable;
        calls=0;
        assert filter(view,"image/png",immutable).isEmpty() && calls==1;
        view.type="video/mp4";
        assert filter(view,"image/png",immutable)==immutable;
        view.type=null;
        view.scheme="https";
        assert filter(view,null,immutable)==immutable;
        flags.put(expected+"_test1|0",32);
        assert filter(view,null,immutable).isEmpty();
        view.skip=true;
        assert filter(view,null,immutable)==immutable;
        view.skip=false;
        view.broken=true;
        assert filter(view,null,immutable)==immutable;
        view.broken=false;
        HookParam guard=request(view,null,immutable);
        guard.failed=true;
        query.after(guard);
        assert guard.result==immutable;
        guard.failed=false;
        guard.skipped=true;
        query.after(guard);
        assert guard.result==immutable;
        original=view;
        selected=Set.of("test0|0","test0|999");
        guard=new HookParam();
        run.after(guard);
        assert root.clicked==0;
        flags.put(expected+"_test0|999",1);
        run.after(guard);
        assert root.clicked==2;
        root.clicked=0;
        new CleanShareMenu().init();
        expected="system_framework_clean_share_apps";
        selected=Set.of("test0|999");
        original=new Intent("send");
        run.after(guard);
        assert root.clicked==1;
        assert filter(original,null,List.of(a)).size()==1;
        selected=Set.of("test1");
        for(String action : List.of("send","multiple","sendto")){
            var send=new Intent(action);
            assert filter(send,null,immutable).isEmpty();
            send.scheme="mailto";
            assert filter(send,null,immutable)==immutable;
        }
        assert filter(view,null,immutable)==immutable;
        run=null;
        legacy=true;
        new CleanProcessTextMenu().init();
        expected="system_framework_clean_process_text_apps";
        assert fallback==1 && exact==2 && run==null;
        assert filter(original,null,immutable)==immutable;
        assert filter(new Intent("text"),null,immutable).isEmpty();
        selected=Set.of();
        assert filter(new Intent("text"),null,immutable)==immutable;
    }
}""")
    files = ['CleanOpenMenu', 'CleanShareMenu', 'CleanProcessTextMenu', 'ChooserFilter']
    sources = [*out.glob('*.java'), *(rules / (name+'.java') for name in files)]
    subprocess.run(['javac', '-encoding', 'UTF-8', '-d', out, *sources], check=True)
    subprocess.run(['java', '-ea', '-cp', out, target+'.Check'], check=True)
