#!/usr/bin/env python3
"""Run with a JDK 17+ against the actual two portal rules. Only inert synthetic objects are used."""
from pathlib import Path
import os,subprocess,sys,tempfile
root=Path(__file__).resolve().parents[2]
rules=root/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/contentextension'
files=[rules/(n+'.java') for n in ('LinkOpenMode','UseThirdPartyBrowser')]
assert all(f.is_file() for f in files)
for f in files:
    code=f.read_text(encoding='utf8')
    assert 'XposedLog.' not in code and 'printStackTrace(' not in code and 'hookAllMethods(' not in code
with tempfile.TemporaryDirectory() as directory:
    cwd=Path(directory)
    def unit(fqn,body):
        package,_,simple=fqn.rpartition('.')
        (cwd/(simple+'.java')).write_text(('package '+package+';\n' if package else '')+body, encoding='utf8')
    unit('android.net.Uri',"""
import java.net.*;
import java.nio.charset.StandardCharsets;
public class Uri {
    final String raw;
    private Uri(String v){raw=java.util.Objects.requireNonNull(v);}
    public static Uri parse(String s){ return new Uri(s); }
    public String toString(){return raw;}
    public String getScheme(){try{return URI.create(raw).getScheme();}catch(Exception e){return null;}}
    public String getHost(){try{return URI.create(raw).getHost();}catch(Exception e){return null;}}
    public static String encode(String s){ return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+","%20"); }
    public static String decode(String s){ try{return URLDecoder.decode(s.replace("+","%2B"), StandardCharsets.UTF_8);}catch(Exception e){return "";} }
}""")
    unit('android.os.Bundle','public class Bundle extends java.util.HashMap<String,Object> {}')
    unit('android.content.Intent',"""
import android.net.Uri;
import java.util.*;
public class Intent {
    public static String ACTION_VIEW="android.intent.action.VIEW",ACTION_WEB_SEARCH="android.intent.action.WEB_SEARCH";
    public static int FLAG_GRANT_READ_URI_PERMISSION=1,FLAG_GRANT_WRITE_URI_PERMISSION=2,FLAG_GRANT_PERSISTABLE_URI_PERMISSION=64,
       FLAG_GRANT_PREFIX_URI_PERMISSION=128,FLAG_ACTIVITY_NEW_TASK=0x10000000;
    public Uri data; public String action,pkg,type; public Object component,selector,clip; public int flags;
    public android.os.Bundle extras=new android.os.Bundle(); public android.os.Bundle getExtras(){return extras;}
    public Intent(){}
    public Intent(String a){action=a;}
    public Intent(String a,Uri u){this(a);data=u;}
    public Intent(Intent i){this(i.action,i.data);pkg=i.pkg;flags=i.flags;extras.putAll(i.extras);}
    public Uri getData(){return data;} public String getAction(){return action;} public String getPackage(){return pkg;}
    public Object getSelector(){return selector;} public Object getComponent(){return component;}
    public String getType(){return type;} public Object getClipData(){return clip;} public int getFlags(){return flags;}
    public Intent setPackage(String p){pkg=p;return this;} public Intent setFlags(int f){flags=f;return this;}
    public Intent setData(Uri u){data=u;return this;} public Intent setDataAndType(Uri u,String t){data=u;type=t;return this;}
    public Intent setAction(String a){action=a;return this;} public void addCategory(String s){}
    public Intent putExtra(String k,boolean b){extras.put(k,b);return this;}\n    public Intent putExtra(String k,String v){extras.put(k,v);return this;}
}""")
    unit('android.content.pm.ResolveInfo','public class ResolveInfo {public ActivityInfo activityInfo=new ActivityInfo();}')
    unit('android.content.pm.ActivityInfo','public class ActivityInfo {public String packageName;}')
    unit('android.content.pm.PackageManager',"""
import android.content.Intent;
public class PackageManager {
 public static int MATCH_DEFAULT_ONLY=65536;
 public boolean queriedUserInput,missingInfo;
 public String route="example.default"; public boolean unavailable=false; public int hits;
 public ResolveInfo resolveActivity(Intent i,int flags){
    if(Intent.ACTION_WEB_SEARCH.equals(i.getAction())&&!i.extras.isEmpty())queriedUserInput=true;
    hits++; if(unavailable)throw new SecurityException(); if(route==null)return null;
    ResolveInfo r=new ResolveInfo();r.activityInfo.packageName=route;if(missingInfo)r.activityInfo=null;return r;
 }
}""")
    unit('android.content.Context',"""
import android.content.pm.PackageManager;
public class Context {
 public final PackageManager pm=new PackageManager();
 public PackageManager getPackageManager(){return pm;}
 public int broadcasts,starts,attempts;public boolean notFound; public Intent last; public boolean fail;
 public void sendBroadcast(Intent i){if(fail)throw new SecurityException(); broadcasts++;last=i;}
 public void startActivity(Intent i){attempts++;if(notFound)throw new IllegalStateException();if(fail)throw new SecurityException(); starts++;last=i;}
}""")
    unit('android.app.SearchManager','public class SearchManager { public static String QUERY="query"; }')
    unit('android.text.TextUtils','public class TextUtils {public static boolean isEmpty(String v){return v==null||v.isEmpty();}}')
    unit('com.sevtinge.hyperceiler.common.utils.PrefsBridge',"""
public class PrefsBridge { public static int mode,bits; public static boolean browser;
 public static int getStringAsInt(String k,int d){return mode;}
 public static boolean getBoolean(String k){return switch(k){case "content_extension_browser"->browser;case "system_framework_freeform_jump"->(bits&1)!=0;
 case "system_framework_freeform_content_extension"->(bits&2)!=0;default->false;};}
}""")
    hook='io.github.lingqiqi5211.ezhooktool.xposed.'
    unit(hook+'EzXposed','public class EzXposed {public static android.content.Context app; public static android.content.Context getAppContextOrNull(){return app;}}')
    unit(hook+'common.HookParam',"""
public class HookParam { public Object result;public Object[] args;public boolean skipped,thrown;public int changes;
 public HookParam(Object r,Object...a){result=r;args=a;} public Object[] getArgs(){return args;}
 public boolean isSkipped(){return skipped;} public boolean getHasThrowable(){return thrown;}
 public Object getResult(){return result;} public void setResult(Object r){result=r;changes++;}
}""")
    unit(hook+'java.IMethodHook','import '+hook+'common.HookParam; public interface IMethodHook {default void after(HookParam p){}default void before(HookParam p){}}')
    unit('com.sevtinge.hyperceiler.libhook.base.BaseHook','import '+hook+'java.*;'+"""
import java.lang.reflect.*;
import java.util.*;
public abstract class BaseHook {
 public static String ACTION_PREFIX="test.";public static Class<?> target;
 public static Map<Method,Object> hooks=new HashMap<>();
 public abstract void init();
 public static Class<?> findClassIfExists(String v){return target;}
 public static Method findMethodExactIfExists(Class<?> c,String n,Class<?>...p){
    try{return c.getDeclaredMethod(n,p);}catch(Exception ex){return null;}
 }
 public static void hookMethod(Method m,IMethodHook h){hooks.put(m,h);}
}""")
    unit('Probe','import '+hook+'EzXposed;import '+hook+'java.*;import '+hook+'common.HookParam;'+"""
import android.content.*;
import android.net.Uri;
import com.sevtinge.hyperceiler.libhook.rules.contentextension.*;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.*;
public class Probe {
 public static class Model {
   public String getIntent(){return "";} public String getDetailUrl(){return URL;}
 }
 static class Host {
   static Intent generateOpenIntent(Context c,Model m){return null;}
   static Intent generateOpenIntent(Context c,String s,String t){return null;}
   static Intent generateOpenIntent(Context c,String s){return null;}
   static void generateOpenIntent(Object c,Model m){}
   static Intent getIntentWithBrowser(String s){return null;}
   static void openGlobalSearch(Context c,String q,String from){}
 }
 static class BrowserOnly {static Intent getIntentWithBrowser(String s){return null;}}
 static class Prior extends Model {}
 static class Legacy {static Intent generateOpenIntent(Context c,Prior m){return null;}}
 static class Other {static void generateOpenIntent(Context c,Model m){} static void getIntentWithBrowser(String s){} }
 static final String URL="https://example.invalid/path?x=1&y=2#z";
 static final String WRAP="mibrowser://home?origin=contentextension&web_url=";
 static final String MI="com.android.browser";
 static Intent stock(){return new Intent(Intent.ACTION_VIEW,Uri.parse(WRAP+Uri.encode(URL))).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("activity_resizeable",true);}
 static HookParam validate(IMethodHook h,Context c,Intent i){
    HookParam p=new HookParam(i,c,new Model());h.after(p);return p;
 }
 static Object get(String n,Class<?>...types) {return hooks.get(findMethodExactIfExists(target,n,types));}
 static void init(Class<?> cl,int mode){target=cl;hooks.clear();PrefsBridge.mode=mode;new LinkOpenMode().init();new UseThirdPartyBrowser().init();}
 static int checks;
 static void ok(boolean b){checks++;if(!b)throw new AssertionError("condition "+checks);}
 public static void main(String[] args){
    PrefsBridge.browser=true;init(Host.class,0); Context c=new Context();
    IMethodHook link=(IMethodHook)get("generateOpenIntent",Context.class,Model.class);
    IMethodHook wrong=(IMethodHook)get("generateOpenIntent",Context.class,String.class,String.class);
    ok(wrong==null&&link!=null&&hooks.size()==2);
    ok(get("getIntentWithBrowser",String.class)==null);
    ok(get("generateOpenIntent",Context.class,String.class)==null);
    PrefsBridge.browser=false;init(BrowserOnly.class,0);ok(hooks.isEmpty());
    PrefsBridge.browser=true;init(BrowserOnly.class,0);
    IMethodHook standalone=(IMethodHook)get("getIntentWithBrowser",String.class);
    HookParam event=new HookParam(stock(),URL);
    standalone.after(event);ok(event.changes==0);
    EzXposed.app=c;c.pm.route=null;standalone.after(event);ok(event.changes==0);
    c.pm.route="example.default";standalone.after(event);
    ok(event.changes==1&&URL.equals(((Intent)event.result).data.toString()));
    ok(c.starts==0&&c.broadcasts==0&&c.pm.hits==2);
    // Repeated plain links with no freeform mode never need a lookup.
    init(Host.class,0);PrefsBridge.bits=0;
    for(int n=0;n<200;n++){
      ok(validate(link,c,stock().setData(Uri.parse(URL))).changes==0);
    }
    ok(c.pm.hits==2&&c.starts==0&&c.broadcasts==0);
    for(int mode:new int[]{0,2}){
      init(Host.class,mode);
      link=(IMethodHook)get("generateOpenIntent",Context.class,Model.class);
      c=new Context();c.pm.route=mode==2?MI:"example.default";
      ok(get("getIntentWithBrowser",String.class)==null);
      for(int bits=0;bits<=3;bits++){
        PrefsBridge.bits=bits;c.broadcasts=0;
        Intent original=stock();
        HookParam p=validate(link,c,original);
        Intent next=(Intent)p.result;
        ok(p.changes==1&&next!=original&&original.data.toString().startsWith(WRAP)&&original.pkg==null);
        ok(next.flags==original.flags&&next.extras.equals(original.extras)&&URL.equals(next.data.toString()));
        ok(mode==2?MI.equals(next.pkg):next.pkg==null);
        ok(c.starts==0&&c.broadcasts==(bits==3?1:0));
        if(bits==3)ok(c.pm.route.equals(c.last.extras.get("package"))&&c.last.extras.size()==1);
      }
      ok(c.pm.hits==4);
      HookParam p=validate(link,c,stock().setData(Uri.parse(URL)));ok(mode==2?MI.equals(((Intent)p.result).pkg):p.changes==0);
      c.pm.unavailable=true;ok(validate(link,c,stock()).changes==0);c.pm.unavailable=false;
      c.pm.route=null;ok(validate(link,c,stock()).changes==0);
      c.pm.route="another.app";if(mode==2)ok(validate(link,c,stock()).changes==0);
      c.pm.missingInfo=true;ok(validate(link,c,stock()).changes==0);c.pm.missingInfo=false;
      c.pm.route="android";c.broadcasts=0;
      ok(validate(link,c,stock()).changes==(mode==2?0:1)&&c.broadcasts==0);
      c.pm.route=mode==2?MI:"example.default";c.fail=true;ok(validate(link,c,stock()).changes==1);c.fail=false;
      int hits=c.pm.hits;
      for(String value:new String[]{"file:///fixture","intent://example.invalid","mailto:a@example.invalid","content://fixture","https:opaque","http:///nohost","",WRAP+"%",WRAP+Uri.encode("content://fixture"),WRAP+Uri.encode(URL)+"&other=1"}){
        ok(validate(link,c,stock().setData(Uri.parse(value))).changes==0);
      }
      ok(validate(link,c,stock().putExtra("unknown","fixture")).changes==0);
      ok(validate(link,c,stock().putExtra("canOpenWithApp","fixture")).changes==0);
      for(int k=0;k<11;k++){
        Intent i=stock();
        switch(k){case 0 -> i.component=new Object();case 1->i.selector=new Object();case 2->i.pkg="fixture";
        case 3->i.clip=new Object();case 4->i.type="text/plain";case 5->i.data=null;case 6->i.action="OTHER";
        default->i.flags|=new int[]{1,2,64,128}[k-7];}
        ok(validate(link,c,i).changes==0);
      }
      for(int k=0;k<5;k++){
        HookParam z=new HookParam(k==0?null:stock(),k==1?null:c,k==2?null:new Model());z.skipped=k==3;z.thrown=k==4;
        link.after(z);ok(z.changes==0);
      }
      ok(c.pm.hits==hits&&c.starts==0);
      IMethodHook search=(IMethodHook)get("openGlobalSearch",Context.class,String.class,String.class);
      c.pm.hits=0;
      for(int k=0;k<5;k++){
        HookParam z=new HookParam(null,k==0?null:c,k==1?null:k==2?"":"fixture","test");z.skipped=k==3;z.thrown=k==4;
        search.before(z);ok(z.changes==0&&c.attempts==0&&c.pm.hits==0);
      }
      c.pm.route=null;
      HookParam z=new HookParam(null,c,"fixture","test");search.before(z);ok(z.changes==0&&c.attempts==0);
      c.pm.route="example.search";c.pm.unavailable=true;
      search.before(z);ok(z.changes==0&&c.attempts==0);c.pm.unavailable=false;
      c.pm.missingInfo=true;search.before(z);ok(z.changes==0&&c.attempts==0);c.pm.missingInfo=false;
      c.fail=true;search.before(z);ok(z.changes==0&&c.attempts==1&&c.starts==0);c.fail=false;
      c.notFound=true;search.before(z);ok(z.changes==0&&c.attempts==2&&c.starts==0);c.notFound=false;
      search.before(z);
      ok(z.changes==1&&z.result==null&&c.starts==1&&c.attempts==3);
      ok(Intent.ACTION_WEB_SEARCH.equals(c.last.action)&&"fixture".equals(c.last.extras.get("query"))&&c.last.extras.size()==1);
      ok(!c.pm.queriedUserInput);
    }
    init(Other.class,0);ok(hooks.isEmpty());init(null,0);ok(hooks.isEmpty());
    init(Legacy.class,2);ok(hooks.size()==1);init(Legacy.class,1);ok(hooks.isEmpty());
    System.out.println("PASS "+checks+" offline portal routing checks");
 }
}
""")
    if '--sdk' in sys.argv:
        sdk=Path(os.environ['ANDROID_HOME'])/'platforms/android-37.0/android.jar'
        api=[str(p) for p in cwd.glob('*.java') if not p.read_text().startswith('package android.') and p.name!='Probe.java']
        out=cwd/'api'
        out.mkdir()
        subprocess.run(['javac','-classpath',str(sdk),'-d',str(out),*map(str,files),*api],check=True)
    subprocess.run(['javac' ,'--release','17','-encoding','UTF-8','-d',str(cwd),*map(str,files),*map(str,cwd.glob('*.java'))],check=True)
    subprocess.run(['java','-cp',str(cwd),'Probe'],check=True)
