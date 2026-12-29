# SPDX-License-Identifier: AGPL-3.0-or-later
"""在主机上编译真实回调，核对选择器、列表复用和无关请求的读取次数。"""
from pathlib import Path
import argparse
import subprocess
import tempfile

parser = argparse.ArgumentParser()
parser.add_argument('--source-root', type=Path, default=Path(__file__).resolve().parents[2])
parser.add_argument('--measure-only', action='store_true')
options = parser.parse_args()
root = options.source_root.resolve()
rules = root / 'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemframework/others'
files = [rules / (name + '.java') for name in ('BypassForceMiAppStore', 'BypassForceDownloadui', 'NativeFilePicker')]
stubs = {}


def put(pkg, name, body):
    stubs[name + '.java'] = 'package ' + pkg + ';\n' + body


hc = 'com.sevtinge.hyperceiler.'
api = 'io.github.lingqiqi5211.ezhooktool.xposed.'
put('android.net', 'Uri', '''
import java.net.URI;
public final class Uri {
    private final URI u;
    public Uri(String s){u=URI.create(s);}
    public String getScheme(){return u.getScheme();}
    public String getHost(){return u.getHost();}
    public String getPath(){return u.getPath();}
    public String getEncodedPath(){return u.getRawPath();}
    public String getEncodedAuthority(){return u.getRawAuthority();}
    public String getQueryParameter(String key){
        if(u.getQuery()==null)return null;
        for(String pair:u.getQuery().split("&"))if(pair.startsWith(key+"="))return pair.substring(key.length()+1);
        return null;
    }
    public String toString(){return u.toString();}
    public Builder buildUpon(){return new Builder(this);}
    public static class Builder {
        String scheme,path;
        final Uri src;
        Builder(Uri data){src=data;scheme=data.getScheme();path=data.getEncodedPath();}
        public Builder scheme(String s){scheme=s;return this;}
        public Builder path(String s){path=s;return this;}
        public Uri build(){return new Uri(scheme+"://"+src.getEncodedAuthority()+path+"?"+src.u.getRawQuery());}
    }
}
''')
put('android.content', 'Intent', '''
import android.net.Uri;
public class Intent {
    public static final String ACTION_VIEW="view",ACTION_CHOOSER="chooser",ACTION_PICK="pick",
        ACTION_GET_CONTENT="content",ACTION_OPEN_DOCUMENT="file",ACTION_OPEN_DOCUMENT_TREE="tree";
    public static final int FLAG_ACTIVITY_RESET_TASK_IF_NEEDED=4;
    public String action,pkg="fixture",type="text/plain",component;
    public int flags=7;
    public Uri data;
    public Intent target;
    public Intent(String a,String src){action=a;if(src!=null)data=new Uri(src);}
    public Intent(Intent i){action=i.action;pkg=i.pkg;type=i.type;flags=i.flags;component=i.component;data=i.data;}
    public static Intent createChooser(Intent v,Object label){
        Intent i=new Intent(ACTION_CHOOSER,null);i.target=v;return i;
    }
    public void setDataAndType(Uri v,String t){data=v;type=t;}
    public void setData(Uri v){data=v;type=null;}
    public Intent setPackage(String name){pkg=name;return this;}
    public void removeFlags(int f){flags&=~f;}
    public String getPackage(){return pkg;}
    public String getComponent(){return component;}
    public String getType(){return type;}
    public String getAction(){return action;}
    public Uri getData(){return data;}
}
''')
put('android.content.pm', 'ActivityInfo', 'public class ActivityInfo {public String name;}')
put('android.content.pm', 'ResolveInfo', '''
public class ResolveInfo {
    public ActivityInfo activityInfo=new ActivityInfo();
    public ResolveInfo(String s){activityInfo.name=s;}
}''')
put('android.util', 'Log', 'public class Log {public static String getStackTraceString(Throwable e){return "";}}')
put(hc+'common.log', 'XposedLog', '''
public class XposedLog { public static void w(Object... a){} public static void d(Object... a){} }''')
put(hc+'common.utils', 'PrefsBridge', '''
public class PrefsBridge {
    public static int flags,reads;
    public static boolean getBoolean(String key){
        reads++;
        return (flags & switch(key){
            case "system_framework_bypass_force_mi_appstore" -> 1;
            case "system_framework_market_use_detailmini" -> 2;
            default -> throw new AssertionError();
        })!=0;
    }
}''')
put('io.github.libxposed.api', 'XposedInterface', 'public interface XposedInterface { interface HookHandle {} }')
put(api+'common', 'HookParam', '''
public class HookParam {
    public Object[] inputs;
    public Object value;
    public HookParam(Object... args){inputs=args;}
    public Object[] getArgs(){return inputs;}
    public void setResult(Object v){value=v;}
    public Object getResult(){return value;}
}''')
put(api+'java', 'IMethodHook', '''
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public class IMethodHook { public void before(HookParam p){} public void after(HookParam p){} }''')
put(hc+'libhook.base', 'BaseHook', '''
import java.util.*;
import io.github.libxposed.api.XposedInterface;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
public abstract class BaseHook {
    public String TAG="";
    public abstract void init();
    public String getPackageName(){return "";}
    public static Class<?> findClassIfExists(String s){return Object.class;}
    public final List<IMethodHook> hooks=new ArrayList<>();
    public List<XposedInterface.HookHandle> hookAllMethods(Class<?> c,String m,IMethodHook hook){
        hooks.add(hook);return List.of();
    }
    public void findAndHookMethod(String c,String m,Object... args){hooks.add((IMethodHook)args[args.length-1]);}
}''')
put('test', 'Check', '''
import android.content.Intent;
import android.content.pm.ResolveInfo;
import java.util.*;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.rules.systemframework.others.*;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
public class Check {
    static int count;
    static void ok(boolean test){if(!test)throw new AssertionError(count);count++;}
    static Intent before(IMethodHook h,Intent value){
        HookParam p=new HookParam(null,7,value,null);
        h.before(p);return (Intent)p.getArgs()[2];
    }
    public static void main(String[] args){
        var store=new BypassForceMiAppStore();store.init();
        var market=store.hooks.get(0);
        PrefsBridge.flags=3;
        for(int i=0;i<100;i++){
            Intent other=new Intent(Intent.ACTION_VIEW,"https://example.invalid/page?id=sample");
            ok(other==before(market,other));
        }
        System.out.println("一百次普通网页跳转读取偏好 "+PrefsBridge.reads+" 次");
        if(args.length>0)return;
        ok(PrefsBridge.reads==0);
        for(int flags=0;flags<4;flags++){
            PrefsBridge.flags=flags;
            for(String scheme:List.of("market","mimarket")){
                for(String invalid:List.of("search?id=1","details","details?id=","details?id=%20","details/x?id=1",
                         "details:90?id=1","wrong@details?id=sample","details%2F?id=demo","details?other=true")){
                    String src=scheme+"://"+invalid;
                    Intent v=new Intent(Intent.ACTION_VIEW,src);
                    ok(before(market,v)==v&&src.equals(v.data.toString())&&v.flags==7&&v.pkg.equals("fixture"));
                }
                for(String path:List.of("","/","/detailmini")){
                    String suffix="?id=sample&query=one%20two";
                    String src=scheme+"://details"+path+suffix;
                    Intent v=new Intent(Intent.ACTION_VIEW,src);v.component="destination";
                    Intent result=before(market,v);
                    ok(v.data.toString().equals(src)&&v.flags==7&&v.pkg.equals("fixture"));
                    ok((result.target!=null)==((flags&1)!=0));
                    if(result.target!=null)result=result.target;
                    if(flags==0){ok(result==v);continue;}
                    String expected="market://details"+((flags&2)!=0?"/detailmini":path)+suffix;
                    ok(result!=v&&result.data.toString().equals(expected)&&result.type.equals("text/plain"));
                    ok(result.flags==3&&result.pkg==null&&result.component.equals("destination"));
                }
            }
        }
        var downloads=new BypassForceDownloadui();downloads.init();
        Intent v=new Intent("android.intent.action.VIEW_DOWNLOADS",null);
        var wrapped=before(downloads.hooks.get(0),v);
        ok(wrapped.target!=v&&wrapped.target.pkg==null&&v.pkg.equals("fixture"));
        ok(before(downloads.hooks.get(0),wrapped)==wrapped);
        var picker=new NativeFilePicker();picker.init();
        var target=new ResolveInfo("com.android.photopicker.hyper.HyperMainActivity");
        var other=new ResolveInfo("document");
        for(String action:List.of(Intent.ACTION_OPEN_DOCUMENT,Intent.ACTION_GET_CONTENT,Intent.ACTION_PICK,
                                   Intent.ACTION_OPEN_DOCUMENT_TREE,"android.provider.action.PICK_IMAGES","unrelated")){
            for(int mode=0;mode<3;mode++){
                var req=new Intent(action,null);
                if(mode!=2)req.setPackage(null);
                if(mode==1)req.component="specified";
                boolean match=mode==0&&!action.equals("unrelated");
                var p=new HookParam(req);
                picker.hooks.get(0).before(p);ok(match?p.value==req:p.value==null);
                for(var list:List.of(List.of(target),List.of(other),List.of(other,target,target),List.of(target,other))){
                    p.value=list;
                    picker.hooks.get(1).after(p);
                    ok(match&&list.size()>1?List.of(other).equals(p.value):p.value==list);
                }
            }
        }
        System.out.println("通过 "+count+" 项商店、下载和文件选择检查");
    }
}''')

with tempfile.TemporaryDirectory() as folder:
    f = Path(folder)
    for name, code in stubs.items():
        (f / name).write_text(code, 'utf8')
    subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',f,*stubs,*files],cwd=f,check=True,timeout=50)
    subprocess.run(['java','-Dfile.encoding=UTF-8','-Dstdout.encoding=UTF-8','-cp',f,'test.Check']
                   + (['measure'] if options.measure_only else []),cwd=f,check=True,timeout=20)
