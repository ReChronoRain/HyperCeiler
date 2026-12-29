#!/usr/bin/env python3
"""Exercise the chooser picker against read-only results, overlapping targets and a bad label."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
src = (root / 'library/core/src/main/java/com/sevtinge/hyperceiler/utils/PackagesUtils.java').read_text(encoding='utf-8')
start = src.index('    public static List<AppData> getOpenWithApps()')
body = src[start:src.index('    /**', start)]

test = """
import java.util.*;
public class Check {
    static final String TAG="test";
    static class SharedPrefsProvider { static final String AUTHORITY="fixture"; }
    static class AndroidLog {
        static void e(String tag,String text,Throwable error){
            if (!"no label".equals(error.getMessage())) throw new AssertionError(error);
        }
    }
    static class Uri { static String parse(String value){ return value; } }
    static class Intent {
        static final String ACTION_VIEW="view", ACTION_SEND="send", ACTION_SEND_MULTIPLE="multiple";
        String action, data, type;
        boolean bypass;
        Intent(String a){ action=a; }
        Intent(String a,String d){ this(a); data=d; }
        Intent setType(String value){ type=value; return this; }
        Intent setDataAndType(String d,String value){ data=d; return setType(value); }
        void putExtra(String name,boolean value){ bypass=name.equals("HyperCeiler") && value; }
    }
    static class AppData {
        String packageName;
        AppData(String name){ packageName=name; }
    }
    static class ResolveInfo {
        ResolveInfo activityInfo=this;
        AppData applicationInfo;
        boolean invalid;
        ResolveInfo(String name){ applicationInfo=new AppData(name); }
    }
    static class PackageManager {
        static final int MATCH_ALL=1, MATCH_DISABLED_COMPONENTS=2;
        int queries;
        List<ResolveInfo> queryIntentActivities(Intent i,int flags){
            assert i.bypass;
            assert flags==(queries==0 ? 3 : 1);
            queries++;
            var seen=new ResolveInfo("viewer");
            if ("view".equals(i.action)){
                if (i.data.startsWith("content:")){
                    assert "*/*".equals(i.type);
                    var broken=new ResolveInfo("retry");
                    broken.invalid=true;
                    var missing=new ResolveInfo("bad");
                    missing.activityInfo=null;
                    return Arrays.asList(null,missing,new ResolveInfo(null),broken,seen,seen);
                }
                if (i.data.startsWith("https:")) return List.of(seen,new ResolveInfo("retry"));
                assert i.data.startsWith("vnd.youtube:");
                return List.of(seen,new ResolveInfo("video"));
            }
            assert i.data==null && "*/*".equals(i.type);
            if ("send".equals(i.action)) return List.of(new ResolveInfo("hidden"),seen);
            assert "multiple".equals(i.action);
            return List.of(new ResolveInfo("batch"),seen,new ResolveInfo("hidden"));
        }
    }
    static class Context {
        PackageManager getPackageManager(){ return manager; }
    }
    static PackageManager manager=new PackageManager();
    static Context context(){ return manager==null ? null : new Context(); }
    static int attempts;
    static AppData addAppData(ResolveInfo row, PackageManager pm) throws Exception {
        attempts++;
        if(row.invalid) throw new Exception("no label");
        return row.applicationInfo;
    }
""" + body + """
    public static void main(String[] args){
        var names=getOpenWithApps().stream().map(a -> a.packageName).toList();
        assert names.equals(List.of("viewer","retry","video","hidden","batch")) : names;
        assert manager.queries==5 && attempts==6;
        manager=null;
        assert getOpenWithApps().isEmpty();
        System.out.println("Picker: 5 queries, 5 distinct packages, retry, bypass and read-only results OK");
    }
}
"""
with tempfile.TemporaryDirectory() as tmp:
    path = Path(tmp) / 'Check.java'
    path.write_text(test, encoding='utf-8')
    subprocess.run(['javac', '-encoding', 'UTF-8', '-d', tmp, path], check=True)
    subprocess.run(['java', '-ea', '-cp', tmp, 'Check'], check=True)
