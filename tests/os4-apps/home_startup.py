# SPDX-License-Identifier: AGPL-3.0-or-later
"""用 JDK 17 及以上版本运行首页两份实际源码，仅读取工程，所有替身与类文件在临时目录。
--source 指定工程根，--candidate 与 --baseline 可分别指定另存的 app 子树之上一级。
"""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile
import xml.etree.ElementTree as ET

PK='com.sevtinge.hyperceiler.'
PATH=Path('src/main/java/com/sevtinge/hyperceiler')
HOME='app'/PATH/'home'

def read(p):
    return p.read_text('utf-8-sig')

def method(java, signature):
    assert java.count(signature)==1
    start=java.index(signature)
    return java[start:java.index('\n    }',start)+6]

def fixtures(source):
    helper=read(source/'library/common'/PATH/'common/utils/AppLanguageHelper.java')
    # 应用语言及系统回退逻辑取自生产方法，未复制语言决策。
    language='\n'.join(method(helper, name) for name in [
        'public static Locale getCurrentLocale(', 'private static LocaleList getApplicationLocalesSafe(',
        'private static LocaleManager getLocaleManager('])
    scope=read(source/'library/core'/PATH/'utils/ScopeManager.kt')
    for code in ('normalizeScopePackages(service.scope)','normalizeScopePackages(scopePackages).contains(normalizedPackage)',
                 'packageName?.trim()?.lowercase()','normalizeScopePackageName(packageName)?.let(normalized::add)'):
        assert code in scope, '作用域规范化约定发生变化，需重新核对替身'
    return {
    'android.text.TextUtils':'''public class TextUtils {
        public static boolean isEmpty(CharSequence s){return s==null||s.length()==0;}
        public static String join(String d, Iterable<String> a){return String.join(d,a);}
    }''',
    'android.os.Process':'''public class Process {
        public static final int THREAD_PRIORITY_BACKGROUND=10;
        public static void setThreadPriority(int n){}
    }''',
    'android.graphics.drawable.Drawable':'''public class Drawable {
        public int size; public Drawable(int n){size=n;}
    }''',
    'android.os.LocaleList':'''import java.util.Locale;
    public class LocaleList {
        Locale[] v; public LocaleList(Locale... l){v=l;}
        public boolean isEmpty(){return v.length==0;}
        public Locale get(int i){return v[i];}
    }''',
    'android.app.LocaleManager':'''import android.os.LocaleList;
    public class LocaleManager {
        public LocaleList value=new LocaleList();
        public boolean failed;
        public int queries;
        public LocaleList getApplicationLocales(){
            queries++;
            if(failed)throw new IllegalStateException();
            return value;
        }
    }''',
    'android.content.res.Configuration':'''import android.os.LocaleList;
    import java.util.Locale;
    public class Configuration {
        LocaleList value=new LocaleList(Locale.US);
        public Configuration(){}
        public Configuration(Configuration from){value=from.value;}
        public LocaleList getLocales(){return value;}
        public void setLocales(LocaleList x){value=x;}
        public void setLocale(Locale x){value=new LocaleList(x);}
    }''',
    'android.content.res.Resources':'''public class Resources {
        public Configuration config=new Configuration();
        public Configuration getConfiguration(){return config;}
        public static Resources getSystem(){return new Resources();}
    }''',
    'android.content.Context':'''import android.content.res.*;
    import android.content.pm.PackageManager;
    import android.app.LocaleManager;
    public class Context {
        public LocaleManager language=new LocaleManager();
        public Resources resources=new Resources();
        public PackageManager pm=new PackageManager();
        public Resources getResources(){return resources;}
        public PackageManager getPackageManager(){return pm;}
        public String getString(int id){return "title"+id;}
        public <T> T getSystemService(Class<T> cls){return cls.cast(language);}
        public Context getApplicationContext(){return this;}
        public Context createPackageContext(String p,int n){
            if(p.equals("broken.app"))throw new IllegalStateException();
            return new Context();
        }
        public Context createConfigurationContext(Configuration c){resources.config=c;return this;}
        public String getText(int id){return resources.config.getLocales().get(0).toLanguageTag();}
    }''',
    'android.content.pm.PackageManager':'''import java.util.concurrent.*;
    public class PackageManager {
        public static final int GET_META_DATA=128;
        public static class NameNotFoundException extends Exception {}
        public volatile CountDownLatch stop,entered;
        public volatile int calls;
        public ApplicationInfo getApplicationInfo(String p,int flags) throws NameNotFoundException {
            calls++;
            if(p.equals("missing.app"))throw new NameNotFoundException();
            if(stop!=null){
                entered.countDown();
                try{if(!stop.await(4,TimeUnit.SECONDS))throw new AssertionError();}
                catch(InterruptedException e){throw new AssertionError(e);}
            }
            return new ApplicationInfo(p);
        }
    }''',
    'android.content.pm.ApplicationInfo':'''import android.graphics.drawable.Drawable;
    public class ApplicationInfo {
        public String packageName,nonLocalizedLabel;
        public int labelRes=2;
        public static class Data{public boolean getBoolean(String k,boolean def){return true;}}
        public Data metaData=new Data();
        public ApplicationInfo(String p){packageName=p;if(p.equals("fixed.app"))nonLocalizedLabel="fixed";}
        public CharSequence loadLabel(PackageManager pm){return "fallback";}
        public Drawable loadIcon(PackageManager pm){return new Drawable(-1);}
    }''',
    PK+'utils.LanguageHelper':'''import android.app.LocaleManager;
    import android.os.LocaleList;import java.util.Locale;import android.content.Context;
    public class LanguageHelper {
        static final String TAG="test";
        static class AndroidLog{static void w(String tag,String text){}}
        '''+language+'}',
    PK+'utils.ThreadUtils':'''import java.util.concurrent.*;
    public class ThreadUtils {
        public static final BlockingQueue<Runnable> q=new LinkedBlockingQueue<>();
        public static void postOnMainThread(Runnable r){q.add(r);}
        public static Executor getBackgroundExecutor(){return Runnable::run;}
        public static void deliver()throws Exception{q.poll(5, TimeUnit.SECONDS).run();}
    }''',
    PK+'utils.AppIconCache':'''import android.content.Context;import android.graphics.drawable.Drawable;
    public class AppIconCache {
        static final java.util.Set<String> cache=java.util.concurrent.ConcurrentHashMap.newKeySet();
        public static Drawable getCached(Context c,String p,int n){return cache.contains(p+n)?new Drawable(n):null;}
        public static Drawable loadIcon(Context c,String p,int n){
            if(p.equals("broken.app"))return null;
            cache.add(p+n);return new Drawable(n);
        }
    }''',
    PK+'core.R':'''public final class R {public static class string {
        public static int help_cant_see_apps_desc,help_cant_see_apps_desc_no_hidden,help_cant_see_apps_disable,
            help_cant_see_apps_uninstall,help_cant_see_apps_scope;
    }}''',
    PK+'common.utils.PrefsBridge':'''import java.util.*;
    public class PrefsBridge {
        public static boolean sync; public static String key; public static Set<String> saved;
        public static boolean getBoolean(String k,boolean d){return k.endsWith("scope_sync")&&sync;}
        public static Set<String> getStringSet(String k){
            return k.endsWith("scope_sync")?Set.of("b.app","menu"):Set.of(" A.APP ","menu");
        }
        public static void putByApp(String k,Set<String> list){key=k;saved=list;}
    }''',
    PK+'home.Header':'''public class Header {
        public Object id,groupId,iconRes,titleRes,summaryRes,breadCrumbTitleRes,breadCrumbTitle,breadCrumbShortTitleRes,
            breadCrumbShortTitle,key,intent,extras,fragment,fragmentArguments,inflatedXml;
        public boolean displayStatus;
        public CharSequence summary,title;
        public CharSequence getTitle(android.content.res.Resources r){return title;}
    }''',
    PK+'home.HomePageFragment':'''public class HomePageFragment {public static int getHomeHeadersResourceId(){return 1;}}''',
    PK+'home.utils.HeaderUtils':'''public class HeaderUtils {
        public static void loadHeadersFromResource(android.content.Context c,int n,java.util.List<?> a){}
    }''',
    PK+'utils.PackagesUtils':'''public class PackagesUtils {
        public static int calls;
        public static boolean checkAppStatus(android.content.Context c,String name){
            calls++;
            return name.equals("disabled.app");
        }
    }''',
    # 服务用可计数的替身。缺少服务或调用失败均与正式方法一致，返回 null。
    PK+'utils.ScopeManager':'''import java.util.*;
    public class ScopeManager {
        public static Collection<String> service; public static boolean failed;
        public static int queries,sets,visits;
        public static String normalizeScopePackageName(String p){
            return p==null||p.isBlank()?null:p.strip().toLowerCase(Locale.ROOT);
        }
        public static boolean isSystemScopePackage(String p){return "system".equals(normalizeScopePackageName(p));}
        public static Set<String> normalizeScopePackages(Collection<String> names){
            sets++;
            var out=new LinkedHashSet<String>();
            if(names!=null)for(String s:names){visits++;String n=normalizeScopePackageName(s);if(n!=null)out.add(n);}
            return out;
        }
        public static boolean containsScopePackage(Collection<String> names,String p){
            String n=normalizeScopePackageName(p);
            return n!=null&&normalizeScopePackages(names).contains(n);
        }
        public static Set<String> peekNormalizedScopeSync(){
            queries++;
            return service==null||failed?null:normalizeScopePackages(service);
        }
    }'''}


TEST='''import android.content.Context;
import android.os.LocaleList;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.home.*;
import com.sevtinge.hyperceiler.home.utils.HeaderManager;
import com.sevtinge.hyperceiler.utils.*;
import java.util.*;
import java.util.concurrent.*;
import static com.sevtinge.hyperceiler.utils.ScopeManager.*;
public class Check {
    static final Context c=new Context();
    static Header make(String name){var h=new Header();h.title="T";h.summary=name;return h;}
    static String states(List<Header> items){
        StringBuilder out=new StringBuilder();
        for(Header item:items)out.append(item==null?"-":item.displayStatus?'1':'0');
        return out.toString();
    }
    static void expect(Object got,Object wanted){
        if(!Objects.equals(got,wanted))throw new AssertionError("实际 "+got+"，预期 "+wanted);
    }
    static void headers(String[] names){
        var all=Arrays.stream(names).map(Check::make).toList();
        service=Arrays.asList(names);
        for(boolean enabled:List.of(false,true)){
            PrefsBridge.sync=enabled;
            queries=sets=visits=PackagesUtils.calls=0;
            HeaderManager.updateHeaderDisplayStates(c,all);
            expect(HeaderManager.filterDisplayHeaders(all),all);
            System.out.println("scope "+queries+" "+sets+" "+visits+" "+PackagesUtils.calls);
        }
        var items=Arrays.asList(make(" SYSTEM "),make(" A.APP "),make("b.app"),make("menu"),make("disabled.app"),make(null));
        service=Arrays.asList("SYSTEM"," B.APP ",null,"  ","b.app","disabled.app");
        for(boolean on:List.of(false,true)){
            PrefsBridge.sync=on;
            queries=0;
            HeaderManager.updateHeaderDisplayStates(c,items);
            String expected="101001";
            expect(states(items),expected);
            var ordered=HeaderManager.getCustomOrderHeaders(c,items);
            expect(states(ordered),"10101");expect(ordered.get(0)==items.get(0),false);
            var report=HeaderManager.buildHiddenReport(c,items);
            expect(report.unavailableApps,List.of(" - T (disabled.app)"));
            expect(report.noScopedApps,on?List.of(" - T ( A.APP )"):List.of());
            expect(report.hiddenApps,on?List.of(" - T (menu)"):List.of(" - T ( A.APP )"," - T (menu)"));
            System.out.println("calls "+queries);
        }
        service=List.of("a.app");
        HeaderManager.updateHeaderDisplayStates(c,items);expect(states(items),"010001");
        service=List.of();HeaderManager.updateHeaderDisplayStates(c,items);expect(states(items),"000001");
        failed=true;HeaderManager.updateHeaderDisplayStates(c,items);expect(states(items),"110001");
        failed=false;service=null;HeaderManager.updateHeaderDisplayStates(c,items);expect(states(items),"110001");
        var withNull=new ArrayList<>(items);withNull.add(null);
        HeaderManager.applyScopeStateToHeaders(withNull,List.of(" B.APP ","system","b.app"));
        expect(states(withNull),"101001-");
        HeaderManager.saveHeaderPreferencesFromScopeState(withNull,List.of(" SYStem ","b.app"));
        expect(PrefsBridge.key,HeaderManager.PREF_REMOVE_LIST_SCOPE_SYNC);
        expect(new ArrayList<>(PrefsBridge.saved),List.of(" A.APP ","menu","disabled.app"));
        HeaderManager.applyScopeStateToHeaders(withNull,null);expect(states(withNull),"000001-");
        HeaderManager.updateHeaderDisplayStates(c,null);
        expect(HeaderManager.getCustomOrderHeaders(c,null).size(),0);
        expect(HeaderManager.buildHiddenReport(c,null).hasEntries(),false);
        expect(HeaderManager.getDisplayHeaders(c,null).size(),0);
    }
    static void icon(String p,int size,String expected)throws Exception{
        var received=new ArrayList<IconTitleLoader.AppInfo>();
        IconTitleLoader.load(c,p,size,received::add);
        if(received.isEmpty())ThreadUtils.deliver();
        expect(received.size(),1); var app=received.get(0);
        expect(app.label(),expected);expect(app.hyperOsRuntime(),true);
        expect(app.icon().size,p.equals("broken.app")?-1:size);
    }
    static void labels()throws Exception{
        c.language.value=new LocaleList(Locale.FRANCE);c.language.queries=0;
        for(int i=0;i<12;i++)icon("app."+i,32,"fr-FR");
        for(int i=0;i<12;i++)icon("app."+i,32,"fr-FR");
        System.out.println("locale "+c.language.queries+" "+c.pm.calls);
        expect(IconTitleLoader.getCached(c,"app.1",50),null);
        icon("app.1",50,"fr-FR");
        c.language.value=new LocaleList(Locale.GERMANY);
        expect(IconTitleLoader.getCached(c,"app.1",32),null);icon("app.1",32,"de-DE");
        c.resources.config.setLocale(Locale.CHINA);c.language.failed=true;
        icon("app.1",32,"zh-CN");
        c.language.failed=false;icon("app.1",32,"de-DE");
        c.language.value=new LocaleList();icon("app.1",32,"zh-CN");
        c.language=null;icon("app.1",32,"zh-CN");
        icon("broken.app",32,"fallback");icon("fixed.app",32,"fixed");
        c.resources.config.setLocale(Locale.US);icon("app.1",32,"fallback");
        // 服务读取过程中发生语言切换，重复请求仍合并，过期回调不能覆盖切换后的标题。
        c.pm.entered=new CountDownLatch(1);c.pm.stop=new CountDownLatch(1);
        int calls=c.pm.calls;
        List<IconTitleLoader.AppInfo> stale=new ArrayList<>();
        IconTitleLoader.load(c,"busy.app",32,stale::add);
        expect(c.pm.entered.await(4,TimeUnit.SECONDS),true);
        IconTitleLoader.load(c,"busy.app",32,stale::add);
        c.resources.config.setLocale(Locale.KOREA);
        IconTitleLoader.clearLabelCache();c.pm.stop.countDown();ThreadUtils.deliver();
        expect(stale.size(),0);expect(c.pm.calls,calls+1);
        icon("busy.app",32,"ko-KR");expect(c.pm.calls,calls+2);
        List<String> done=new ArrayList<>();
        IconTitleLoader.preloadAll(c,List.of("missing.app","warm.app"),32,()->done.add("end"));
        ThreadUtils.deliver();expect(done,List.of("end"));
        expect(IconTitleLoader.getCached(c,"missing.app",32),null);
        expect(IconTitleLoader.getCached(c,"warm.app",32).label(),"ko-KR");
    }
    public static void main(String[] args){
        try{headers(args);labels();System.out.println("ok");System.exit(0);}
        catch(Throwable t){t.printStackTrace();System.exit(1);}
    }
}'''

def perform(source, tree, baseline):
    headers=ET.parse(source/'app/src/main/res/xml/settings_header.xml')
    names=[e.get('{http://schemas.android.com/apk/res/android}summary') for e in headers.findall('header')]
    names=[s for s in names if s and ('.' in s or s=='system')]
    assert names and len(names)==len(set(names))
    here=Path(__file__).resolve().parent
    with tempfile.TemporaryDirectory(dir=here) as d:
        root=Path(d)
        java=[tree/HOME/'utils/HeaderManager.java',tree/HOME/'IconTitleLoader.java']
        for name,body in fixtures(source).items():
            pkg,_,title=name.rpartition('.')
            file=root/Path(*pkg.split('.'))/(title+'.java')
            file.parent.mkdir(parents=True,exist_ok=True)
            file.write_text('package '+pkg+';\n'+body,'utf8')
            java.append(file)
        check=root/'Check.java'
        check.write_text(TEST,'utf8')
        env=dict(os.environ,JAVA_TOOL_OPTIONS='-XX:-UsePerfData')
        subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',root,*java,check],cwd=root,env=env,check=True)
        out=subprocess.check_output(['java','-cp',root,'Check',*names],cwd=root,env=env,encoding='utf8',timeout=18).splitlines()
    n=len(names)
    expected=[(1,1,n),(1,n+1,n*(n+1))] if baseline else [(0,0,0),(1,1,n)]
    for i,counts in enumerate(expected):
        tag,*args=out[i].split()
        assert tag=='scope' and tuple(map(int,args[:3]))==counts and int(args[3])==sum('.' in v for v in names),out
    assert out[2:]==['calls '+('3' if baseline else '0'),'calls 3','locale '+('48' if baseline else '24')+' 12','ok'],out
    print(('优化前' if baseline else '优化后')+'，首页可管理条目数',n)
    for label,val in zip(['同步关闭','同步开启'],out):
        print(label,'作用域读取、集合构造、逐项规范化、应用状态检查次数',*val.split()[1:])
    print('首批十二项加载及同项缓存命中，应用语言读取、包信息查询次数',*out[4].split()[1:])
if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('--source',type=Path,default=Path(__file__).resolve().parents[2])
    parser.add_argument('--candidate',type=Path)
    parser.add_argument('--baseline',type=Path)
    args=parser.parse_args()
    if args.baseline:perform(args.source.resolve(),args.baseline.resolve(),True)
    perform(args.source.resolve(),(args.candidate or args.source).resolve(),False)
    print('首页列表、个性化语言、失败回退、缓存失效、并发合并及过期回调检查通过。')
