# SPDX-License-Identifier: AGPL-3.0-or-later
"""JDK 17+. Exercise the production picker loader and ordering code on a fixed app set."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[2]
CORE = ROOT / 'library/core/src/main/java/com/sevtinge/hyperceiler'
HC = 'com.sevtinge.hyperceiler.'
STUBS = {
    'android.os.Parcelable': 'public interface Parcelable {}',
    'android.content.Intent': '''
public class Intent {
    public static final String ACTION_MAIN="main", ACTION_PROCESS_TEXT="text", CATEGORY_LAUNCHER="launch";
    public Intent() {}
    public Intent(String action) {}
    public Intent setAction(String action){return this;}
    public Intent addCategory(String cat){return this;}
    public Intent setType(String type){return this;}
    public Intent putExtra(String name,boolean val){return this;}
}''',
    'android.content.pm.ApplicationInfo': '''
public class ApplicationInfo implements android.os.Parcelable {
    public static int reads;
    public final String packageName, label;
    public ApplicationInfo(String id, String text){packageName=id;label=text;}
    public String loadLabel(PackageManager pm){reads++;return label;}
}''',
    'android.content.pm.ResolveInfo': '''
public class ResolveInfo implements android.os.Parcelable {
    public static class Info { public ApplicationInfo applicationInfo; }
    public Info serviceInfo, activityInfo;
    public ResolveInfo(ApplicationInfo app){
        serviceInfo=activityInfo=new Info();
        activityInfo.applicationInfo=app;
    }
    public String loadLabel(PackageManager pm){return activityInfo.applicationInfo.loadLabel(pm);}
}''',
    'android.content.pm.PackageManager': '''
import java.util.*;
import android.content.Intent;
public class PackageManager {
    public static final int MATCH_ALL=1, GET_ACTIVITIES=2, MATCH_DEFAULT_ONLY=4, MATCH_DISABLED_COMPONENTS=8;
    public final List<ApplicationInfo> items=new ArrayList<>();
    public List<ApplicationInfo> getInstalledApplications(int flags){return items;}
    public List<ResolveInfo> queryIntentActivities(Intent intent,int flags){
        return items.stream().map(ResolveInfo::new).toList();
    }
    public List<ResolveInfo> queryIntentServices(Intent intent,int flags){return queryIntentActivities(intent,flags);}
}''',
    HC+'common.log.AndroidLog': '''
public class AndroidLog {
    public static void e(String tag,String msg,Exception e){throw new AssertionError(e);}
}''',
    HC+'model.data.AppData': '''
public class AppData {
    public String label,packageName,activityName;
    public boolean isSelected;
}''',
    HC+'utils.PackagesUtils': '''
import java.util.*;
import android.content.pm.*;
import android.os.Parcelable;
import com.sevtinge.hyperceiler.model.data.AppData;
public class PackagesUtils {
    public static PackageManager pm=new PackageManager();
    public interface IPackageCode {List<Parcelable> getPackageCodeList(PackageManager pm);}
    public static List<AppData> getOpenWithApps(){return List.of();}
    public static List<AppData> getPackagesByCode(IPackageCode provider){
        List<AppData> rows=new ArrayList<>();
        for (var entry:provider.getPackageCodeList(pm)){
            var info=entry instanceof ResolveInfo r ? r.activityInfo.applicationInfo : (ApplicationInfo)entry;
            var row=new AppData();
            row.label=info.loadLabel(pm);
            row.packageName=info.packageName;
            row.activityName="Main";
            rows.add(row);
        }
        return rows;
    }
}'''
}
PICKER = '''
import java.util.*;
import java.text.Collator;
import com.sevtinge.hyperceiler.model.data.AppData;
public class SubPickerActivity {
    public static final int APP_OPEN_MODE=0, LAUNCHER_MODE=1, CALLBACK_MODE=2, INPUT_MODE=3, PROCESS_TEXT_MODE=4,
        ALL_APPS_MODE=5, SCOPE_MODE=6, LAUNCHER_PICK_MODE=7, IME_MODE=8;
    public int mModeSelection;
    public String mKey="test";
    public Set<String> selected=new HashSet<>();
    public LinkedHashSet<String> getPersistedSelectedPackages(){return new LinkedHashSet<>(selected);}
    class Store {
        Set<String> getStringSet(String key){return selected;}
        String getString(String k,String d){return "app.20|Main";}
    }
    Store PrefsBridge=new Store();
    public List<AppData> sort(List<AppData> rows){return processAppData(new ArrayList<>(rows));}
'''
TRIAL = '''
import com.sevtinge.hyperceiler.model.data.*;
import com.sevtinge.hyperceiler.utils.PackagesUtils;
import com.sevtinge.hyperceiler.sub.SubPickerActivity;
import android.content.pm.ApplicationInfo;
import java.util.*;
import java.text.Collator;
public class Trial {
    public static void main(String[] args) {
        var loader=new AppDataManager();
        var picker=new SubPickerActivity();
        var apps=PackagesUtils.pm.items;
        Locale.setDefault(Locale.US);
        int n=583;
        for(int i=0;i<n;i++)apps.add(new ApplicationInfo(i==0?"com.android.apps.tag":"app."+i,"L"+(i%93)));
        Collections.shuffle(apps,new Random(71));
        apps.add(new ApplicationInfo("app.1","DUPLICATE"));
        var collator=Collator.getInstance(Locale.getDefault());
        int reads=0;
        for(int mode=1;mode<=8;mode++){
            picker.mModeSelection=mode;
            for(int mod:new int[]{0,1,3,8}){
                picker.selected.clear();
                if(mod>0)for(int i=0;i<n;i+=mod)picker.selected.add(i==0?"com.android.apps.tag":"app."+i);
                List<ApplicationInfo> expected=new ArrayList<>(apps.subList(0,n));
                expected.sort(Comparator.comparing((ApplicationInfo a)->a.label,collator));
                expected.sort(Comparator.comparing((ApplicationInfo a)->!a.packageName.equals("com.android.apps.tag")));
                expected.sort(Comparator.comparing((ApplicationInfo a)->!picker.selected.contains(a.packageName)));
                boolean front=mode==2||mode==7;
                if(front)expected.sort(Comparator.comparing((ApplicationInfo a)->!a.packageName.equals("app.20")));
                ApplicationInfo.reads=0;
                List<AppData> result=picker.sort(loader.getAppInfo(mode));
                assert result.size()==n;
                for(int i=0;i<n;i++){
                    String pkg=expected.get(i).packageName;
                    assert result.get(i).packageName.equals(pkg);
                    assert result.get(i).label.equals(expected.get(i).label);
                    assert result.get(i).isSelected==(picker.selected.contains(pkg)||(front&&pkg.equals("app.20")));
                }
                if(mode==5&&mod==3)reads=ApplicationInfo.reads;
                if(args.length==0)assert ApplicationInfo.reads==n;
            }
        }
        assert loader.getAppInfo(-1).isEmpty();
        assert loader.getAppInfo(0).isEmpty();
        apps.clear();
        for(int mode=1;mode<=8;mode++)assert picker.sort(loader.getAppInfo(mode)).isEmpty();
        System.out.println("PASS 8 modes x 4 selections, duplicate package, equal labels, tag and launcher order, empty input");
        System.out.println("ALL_APPS_MODE 583 rows label reads "+reads);
    }
}'''


def check(before=None):
    def read(name):
        source = CORE/name
        return (source if before is None else before/(source.name+'.before')).read_text('utf8')

    picker = read('sub/SubPickerActivity.java')
    order = picker[picker.index('    private List<AppData> processAppData('):]
    order = order[:order.index('\n    }')+6]
    manager = read('model/data/AppDataManager.java')
    sources = dict(STUBS)
    sources[HC+'sub.SubPickerActivity'] = PICKER + order + '\n}\n'
    sources[HC+'model.data.AppDataManager'] = manager.partition(';')[2]
    if before is None:
        adapter = read('model/adapter/AppDataAdapter.java')
        icons = adapter[adapter.index('private void updateAppIcon('):adapter.index('private int getTargetIconSize(')]
        assert icons.index('mAppIcon.setTag(') < icons.index('AppIconCache.getCached(')
        assert adapter.index('setupClickListeners();') < adapter.index('public void bind(')
        assert 'mode == SubPickerActivity.INPUT_MODE && key != null' in adapter
        assert 'mAppListAdapter.getData().size()' not in picker
        assert 'mCurrentAppDataList' not in picker
    with tempfile.TemporaryDirectory() as tmp:
        out = Path(tmp)
        for name, code in sources.items():
            path = out/(name.replace('.', '/')+'.java')
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text('package '+name.rpartition('.')[0]+';\n'+code, encoding='utf8')
        (out/'Trial.java').write_text(TRIAL, encoding='utf8')
        subprocess.run(['javac','-encoding','UTF-8','--release','17','-d',tmp,*map(str,out.rglob('*.java'))], check=True)
        subprocess.run(['java','-ea','-cp',tmp,'Trial',*(['before'] if before else [])], check=True)


if __name__ == '__main__':
    check()
