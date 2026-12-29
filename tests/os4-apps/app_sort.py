#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the production AppDefaultSort callbacks against isolated JVM app layouts."""
from pathlib import Path
import subprocess
import tempfile
from xml.etree import ElementTree

APP = 'com.miui.appmanager'
API = 'io.github.lingqiqi5211.ezhooktool.xposed'
LIB = 'com.sevtinge.hyperceiler.libhook'
REPO = Path(__file__).resolve().parents[2]
HOOK = Path('library/libhook/src/main/java') / LIB.replace('.', '/') / 'rules/securitycenter/app/AppDefaultSort.java'


def test(root, hook, modern):
    def source(qualified, body):
        package, name = qualified.rsplit('.', 1)
        path = root / package.replace('.', '/') / (name + '.java')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text('package ' + package + ';\n' + body, encoding='utf8')

    source('android.os.Bundle', """
import java.util.HashMap;
public class Bundle {
    final HashMap<String,Object> data = new HashMap<>();
    public Bundle(){}
    public void putInt(String k,int v){data.put(k,v);}
    public int getInt(String k){return getInt(k,0);}
    public int getInt(String k,int fallback){return (int)data.getOrDefault(k,fallback);}
    public void putString(String k,String v){data.put(k,v);}
    public String getString(String k){return (String)data.get(k);}
    public int size(){return data.size();}
}
""")
    source('androidx.fragment.app.Fragment', 'public class Fragment {}')
    source('com.sevtinge.hyperceiler.common.utils.PrefsBridge', """
public class PrefsBridge {
    public static int order;
    public static int getStringAsInt(String key,int fallback){
        assert "security_center_app_default_sort".equals(key);
        return order;
    }
}
""")
    source(API + '.common.HookParam', """
public final class HookParam {
    private final Object owner;
    private final Object[] args;
    public HookParam(Object owner,Object state){this.owner=owner;args=new Object[]{state};}
    public Object getThisObject(){return owner;}
    public Object[] getArgs(){return args;}
}
""")
    source(API + '.java.IMethodHook', """
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public interface IMethodHook {
    default void before(HookParam p) throws Throwable {}
    default void after(HookParam p) throws Throwable {}
}
""")
    source(LIB + '.base.BaseHook', """
import android.os.Bundle;
import java.util.*;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public abstract class BaseHook {
    public abstract void init() throws Throwable;
    public static final Map<String,IMethodHook> callbacks=new HashMap<>();
    public static Class<?> findClassIfExists(String name){
        try{return Class.forName(name,false,BaseHook.class.getClassLoader());}
        catch(ClassNotFoundException missing){return null;}
    }
    static void attach(Class<?> c,String method,IMethodHook callback){
        try { c.getDeclaredMethod(method, Bundle.class); }
        catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
        String name=c.getName()+"."+method;
        if(callbacks.putIfAbsent(name,callback)!=null)throw new AssertionError("duplicate "+name);
    }
    public static void findAndHookMethod(Class<?> c,String method,Object... params){
        assert params.length==2 && params[0]==Bundle.class;
        attach(c,method,(IMethodHook)params[1]);
    }
    public static Bundle dispatch(Object object,String name,Bundle state) throws Throwable {
        var p=new HookParam(object,state);
        var callback=callbacks.get(object.getClass().getName()+"."+name);
        if(callback!=null)callback.before(p);
        return (Bundle)p.getArgs()[0];
    }
}
""")
    # Separate classpaths prevent a legacy run from seeing the modern class by accident.
    fragments = ['AppFragment', 'ManageFragment'] if modern else ['a']
    for cls in fragments:
        source(APP + '.fragment.' + cls, """
public class %s extends androidx.fragment.app.Fragment {
    public void onActivityCreated(String ignored){}
    public void onActivityCreated(android.os.Bundle state){}
}
""" % cls)
    fields = '    public androidx.fragment.app.Fragment base;\n' + '\n'.join('    public com.miui.appmanager.fragment.%s f%d;' % (cls, i)
                       for i, cls in enumerate(fragments))
    source(APP + '.AppManagerMainActivity', """
public class AppManagerMainActivity {
%s
    protected void onCreate(android.os.Bundle state){}
}
""" % fields)
    source(APP + '.SortTest', """
import android.os.Bundle;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.app.AppDefaultSort;
public class SortTest {
    static final String OLD="current_sory_type", NEW="current_sort_type";
    static Bundle saved(){
        Bundle b=new Bundle();
        b.putString("keep","fixture");
        b.putInt(OLD,8);b.putInt(NEW,9);
        return b;
    }
    static void expect(Bundle b,int order,boolean present){
        boolean valid=order>=1 && order<=4;
        if(!valid && !present){assert b==null:"unexpected state for "+order;return;}
        assert b!=null && b.size()==(present?3:2):"wrong state size for "+order;
        if(present)assert "fixture".equals(b.getString("keep"));
        assert b.getInt(OLD,-99)==(valid?order-1:8):"old sort key, order "+order;
        assert b.getInt(NEW,-99)==(valid?order-1:9):"new sort key, order "+order;
    }
    public static void main(String[] args) throws Throwable {
        boolean modern=args[0].equals("modern");
        var activity=new AppManagerMainActivity();
        String target="com.miui.appmanager.fragment."+(modern?"ManageFragment":"a");
        var managed=Class.forName(target).getConstructor().newInstance();
        if(!modern)assert BaseHook.findClassIfExists("com.miui.appmanager.fragment.ManageFragment")==null;
        PrefsBridge.order=2;
        new AppDefaultSort().init();
        assert BaseHook.callbacks.containsKey(target+".onActivityCreated"):BaseHook.callbacks.keySet();
        assert BaseHook.callbacks.containsKey(activity.getClass().getName()+".onCreate");
        BaseHook.dispatch(activity,"onCreate",null);
        BaseHook.dispatch(new AppManagerMainActivity(),"onCreate",saved());
        assert BaseHook.callbacks.containsKey(target+".onActivityCreated"):BaseHook.callbacks.keySet();
        assert !BaseHook.callbacks.containsKey("com.miui.appmanager.fragment.AppFragment.onActivityCreated");
        for(int order:new int[]{1,2,3,4,0,-1,5,42,Integer.MIN_VALUE,Integer.MAX_VALUE}){
            PrefsBridge.order=order;
            for(boolean present:new boolean[]{false,true}){
                Bundle state=present?saved():null;
                Bundle activityState=BaseHook.dispatch(activity,"onCreate",state);
                expect(activityState,order,present);
                expect(BaseHook.dispatch(managed,"onActivityCreated",present?saved():null),order,present);
            }
        }
        System.out.println("PASS "+args[0]+": "+target+", two sort keys, saved/null state, invalid values, repeated creation");
    }
}
""")
    subprocess.run(['javac', '-encoding', 'UTF-8', '--release', '17', '-d', root,
                    hook, *sorted(root.rglob('*.java'))], check=True)
    subprocess.run(['java', '-ea', '-cp', root, APP + '.SortTest',
                    'modern' if modern else 'legacy'], check=True)


def labels():
    res = REPO / 'library/core/src/main/res'
    arrays = ElementTree.parse(res / 'values/arrays_app.xml')
    names = [v.text for v in arrays.findall(".//*[@name='app_sort']/item")]
    values = [v.text for v in arrays.findall(".//*[@name='app_sort_value']/item")]
    assert values == ['0', '1', '2', '3', '4']
    assert names == ['@string/app_sort_' + key for key in ('running', 'name', 'frequency', 'storage', 'install')]
    for region, label in [('CN', '最近使用时间'), ('TW', '最近使用時間'), ('HK', '最近使用時間')]:
        strings = ElementTree.parse(res / f'values-zh-r{region}/strings_app.xml')
        assert strings.findtext(".//string[@name='app_sort_frequency']") == label
    print('PASS sort labels and stable preference values')


if __name__ == '__main__':
    labels()
    for modern in (True, False):
        with tempfile.TemporaryDirectory() as work:
            test(Path(work), REPO / HOOK, modern)
