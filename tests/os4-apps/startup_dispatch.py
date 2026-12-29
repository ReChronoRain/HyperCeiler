# SPDX-License-Identifier: AGPL-3.0-or-later
"""用可控的主线程和后台队列执行实际启动代码，覆盖页面重建、退出和重复触发。"""
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

base = Path(__file__).resolve().parents[2]
app = 'com.sevtinge.hyperceiler'
src = base / 'app/src/main/java/com/sevtinge/hyperceiler'
test = {
    'android.content.Context': '''public class Context {
        public Context getApplicationContext() { return Probe.app; }
        public java.util.concurrent.Executor getMainExecutor() { return Probe.main::add; }
    }''',
    'io.github.libxposed.service.XposedServiceHelper': '''public class XposedServiceHelper {
        public interface OnServiceListener {}
        public static void registerListener(OnServiceListener l) { Probe.record("监听"); }
    }''',
    'ui.HomePageActivity': 'public class HomePageActivity extends FragmentActivity {}',
    'ui.HyperCeilerTabActivity': 'public class HyperCeilerTabActivity extends FragmentActivity {}',
    'androidx.fragment.app.FragmentActivity': '''public class FragmentActivity extends Context {
        public boolean closed;
        public boolean isFinishing(){return closed;}
        public boolean isDestroyed(){return closed;}
    }''',
    'libhook.utils.api.ThreadPoolManager': '''public class ThreadPoolManager {
        public static void execute(Runnable r){ Probe.work.add(r); }
    }''',
    'libhook.utils.pkg.CheckModifyUtils': '''public class CheckModifyUtils {
        public static final CheckModifyUtils INSTANCE = new CheckModifyUtils();
        public static final int XIAOMI_SIGNATURE = 1;
        public boolean isApkModified(Context c,String pkg,int cert) {
            assert c==Probe.app && cert==1;
            return pkg.equals("com.miui.home");
        }
        public void setCheckResult(String pkg,boolean b){ Probe.record(pkg+b); }
    }''',
    'utils.ScopeManager': '''public class ScopeManager {
        public static Object service;
        public static Object getService(){return service;}
    }''',
    'utils.NoticeProcessor': '''public class NoticeProcessor {
        public record NoticeResult(int id) {}
        public static NoticeResult result = new NoticeResult(1);
        public static NoticeResult process(Context c){assert c==Probe.app; return result;}
        public static boolean isNeedShowTosDialog(NoticeResult n){return n!=null;}
        public static void showTosDialog(Context c,NoticeResult n){assert c==Probe.current; Probe.record("协议");}
        public static void showNoticeDialog(Context c,NoticeResult n){assert c==Probe.current; Probe.record("公告");}
    }''',
    'search.SearchHelper': '''public class SearchHelper {
        public static void initIndex(Context c, boolean force){assert c==Probe.app && !force; Probe.record("索引");}
    }''',
}
for name, method, args, label in [
    ('common.utils.PrefsBridge', 'initForApp', 'Context c', '配置'),
    ('common.utils.shell.ShellInit', 'init', '', '命令环境'),
    ('home.banner.HomePageBannerManager', 'prepareSignature', 'Context c', '签名预取'),
    ('home.manager.PageDecorator', 'decorate', 'FragmentActivity a', '主题'),
    ('utils.LanguageHelper', 'init', 'Context c', '语言'),
    ('utils.LogServiceUtils', 'init', 'FragmentActivity a', '日志'),
    ('utils.LSPosedScopeHelper', 'init', '', '作用域'),
]:
    test[name] = ('public class ' + name.split('.')[-1] + ' { public static void ' +
                  method + '(' + args + '){ Probe.record("' + label + '"); }}')

test['Probe'] = '''
import static com.sevtinge.hyperceiler.home.task.AppInitializer.*;
import com.sevtinge.hyperceiler.utils.*;
import io.github.libxposed.service.XposedServiceHelper.OnServiceListener;
import java.util.*;
public class Probe extends Context implements OnServiceListener {
    public static final Probe app = new Probe();
    public static final Queue<Runnable> work = new ArrayDeque<>(), main = new ArrayDeque<>();
    static final List<String> events = new ArrayList<>();
    public static FragmentActivity current;
    public static void record(String s){events.add(s);}
    static void expect(String... expected){
        assert events.equals(Arrays.asList(expected)) : events;
        events.clear();
    }
    static void drain(){
        assert work.size()==2 && main.isEmpty();
        while(!work.isEmpty()) work.remove().run();
        expect("命令环境","com.miui.securitycenterfalse","com.android.camerafalse","com.miui.hometrue");
        assert main.size()==1;
        main.remove().run();
    }
    public static void main(String[] args){
        attach(app);
        initOnAppCreate(app);
        expect("监听","配置","语言");
        ScopeManager.service = new Object();
        initOnAppCreate(app);
        expect("语言","作用域");
        var first = new HomePageActivity();
        initOnActivityCreate(first);
        assert work.isEmpty() && main.isEmpty();
        expect("签名预取","主题","日志");
        initOnActivityPostFirstFrame(first);
        expect("索引");
        first.closed=true;
        current = new com.sevtinge.hyperceiler.ui.HyperCeilerTabActivity();
        initOnActivityCreate(current);
        expect("签名预取","主题","日志");
        initOnActivityPostFirstFrame(current);
        expect("索引");
        drain();
        expect("协议","公告");
        for(int i=0;i<3;i++){
            current.closed=i==0;
            if(i==1) NoticeProcessor.result=null;
            if(i==2) NoticeProcessor.result=new NoticeProcessor.NoticeResult(-100);
            initOnActivityPostFirstFrame(current);
            expect("索引");
            drain();
            if(i==2) expect("协议"); else expect();
        }
    }
}
'''
with TemporaryDirectory() as tmp:
    files = [src / 'home/task/AppInitializer.java']
    for name, body in test.items():
        path = Path(tmp) / (name.split('.')[-1] + '.java')
        full = name if name.startswith(('android.', 'androidx.', 'io.')) else app + '.' + name
        path.write_text('package ' + full.rsplit('.', 1)[0] + ';\nimport android.content.Context;\nimport androidx.fragment.app.FragmentActivity;\n' +
                        'import ' + app + '.Probe;\nimport ' + app + '.ui.HomePageActivity;\n' + body,
                        encoding='utf8')
        files.append(path)
    subprocess.run(['javac', '-encoding', 'UTF-8', '-d', tmp, *files], check=True)
    subprocess.run(['java', '-ea', '-cp', tmp, app + '.Probe'], check=True, timeout=15)
print('启动阶段顺序、并发去重、公告接收页面、退出和重试检查通过。')
