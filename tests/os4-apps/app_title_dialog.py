# SPDX-License-Identifier: AGPL-3.0-or-later
"""Exercise the production dialog, list binding and callback methods with a host-side AlertDialog.
JDK 17 or newer. Only UI construction and persistence adapters are simulated. No device or project writes.
"""
import shutil
import subprocess
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def method(source,header):
    start=source.index(header)
    indent=source[source.rfind('\n',0,start)+1:start]
    assert not indent.strip() and source.count(header)==1
    end=source.index('\n'+indent+'}',start)
    # Preserve the body, including the original nested button callback, verbatim.
    return source[start:end+len(indent)+2]+'\n'
def capture(adapter,picker):
    assert adapter.index('updateAppName(appInfo);')<adapter.index('setupEditMode(appInfo);')
    assert 'mAppListAdapter = new AppDataAdapter' in picker
    cls='''import android.widget.TextView;
import java.util.*;
import com.sevtinge.hyperceiler.model.data.*;
public class AppDataAdapter {
    final int mMode=SubPickerActivity.INPUT_MODE;
    final AppEditManager mEditManager=new AppEditManager(Trial.KEY);
    final TextView mAppName=new TextView();
    OnItemClickListener mOnItemClickListener;
    public void bind(AppData item){updateAppName(item);setupEditMode(item);}
'''
    for signature in ['public String getDisplayLabel(', 'public void editCallback(', 'public void setOnItemClickListener(',
                      'public interface OnItemClickListener ', 'private void updateAppName(', 'private void setupEditMode(']:
        cls+=method(adapter,signature)
    clp='''import java.util.*;
import com.sevtinge.hyperceiler.model.data.*;
import com.sevtinge.hyperceiler.common.log.AndroidLog;
import android.text.InputFilter;
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper;
public class SubPickerActivity {
    String mKey=Trial.KEY;
    static final String TAG="AppPicker";
    static final int INPUT_MODE=3,CALLBACK_MODE=2,LAUNCHER_PICK_MODE=7;
    int mModeSelection=INPUT_MODE;
    AppDataAdapter mAppListAdapter=new AppDataAdapter();
    List<AppData> mOriginalAppDataList=new ArrayList<>(),found;
    void updateCurrentAppData(List<AppData> data){found=data;}
    void sendCallbackResult(AppData d){throw new AssertionError();}
    SubPickerActivity(AppData d){mOriginalAppDataList.add(d);setupItemClickListener();mAppListAdapter.bind(d);}
    void show(){mAppListAdapter.mOnItemClickListener.onItemClick(null,mOriginalAppDataList.get(0),0);}
    int search(String s){filterAppList(s);return found.size();}
'''
    for sig in ['private void setupItemClickListener(', 'private void handleAppItemClick(', 'private void showEditDialog(', 'private void filterAppList(']:
        clp+=method(picker,sig)
    return {'AppDataAdapter':cls+'}', 'SubPickerActivity':clp+'}'}
STUBS={
'InputFilter':'''package android.text;
public interface InputFilter {
    class LengthFilter implements InputFilter {
        public final int limit;
        public LengthFilter(int value) {limit=value;}
    }
}''',
'DeviceHelper':'''package com.sevtinge.hyperceiler.libhook.utils.api;
public class DeviceHelper {
    public static class System {
        public static boolean os4 = true;
        public static boolean isHyperOSVersion(float v) {return os4 && v==4f;}
    }
}''',
'Drawable':'package android.graphics.drawable; public class Drawable {}',
'TextView':'package android.widget; public class TextView {public String text;public void setText(String s){text=s;} public String getText(){return text;}}',
'R':'package android; public class R {public static class string {public static final int ok=1,cancel=0;}}',
'AndroidLog':'''package com.sevtinge.hyperceiler.common.log;
public class AndroidLog{
    public static void d(String a,String b){}
    public static void e(String a,String b,Exception e){throw new AssertionError(e);}
}''',
'PrefsBridge':'''package com.sevtinge.hyperceiler.common.utils;
import java.util.*;
public class PrefsBridge {
    public static Set<String> data=new LinkedHashSet<>();
    public static int writes;
    public static Set<String> getStringSet(String key){return data;}
    public static void putByApp(String k,Set<String> value){
        if(!"prefs_key_home_title_title_icontitlecustomization".equals(k))throw new AssertionError();
        data=new LinkedHashSet<>(value);writes++;
    }
}''',
'Fixture':'''class View {EditText input=new EditText();EditText findViewById(int id){Trial.test(id==1);return input;}}
class EditText extends android.widget.TextView {
    android.text.InputFilter[] filters={new android.text.InputFilter(){}};
    android.text.InputFilter[] getFilters(){return filters;}
    void setFilters(android.text.InputFilter[] v){Trial.test(v[0]==filters[0]);filters=v;}
    @Override public void setText(String s) {
        for(var filter:filters) if(filter instanceof android.text.InputFilter.LengthFilter f && s.length()>f.limit) {
            int end=f.limit;
            if(end>0 && Character.isHighSurrogate(s.charAt(end-1))) --end;
            s=s.substring(0,end);
        }
        super.setText(s);
    }
}
class R {static class id {static int title=1;}static class layout{static int edit_dialog=2;}static class string{static int edit=3;}}
class LayoutInflater {
    static LayoutInflater from(SubPickerActivity who){return new LayoutInflater();}
    View inflate(int layout,Object container){Trial.test(layout==2&&container==null);return new View();}
}
interface DialogInterface {void dismiss();}
class AlertDialog implements DialogInterface {
    static Builder current;
    interface Click {void click(DialogInterface dialog,int which);}
    interface Cancel {void cancel(DialogInterface dialog);}
    static class Builder {
        View view;Click yes,no;Cancel stop;
        Builder(SubPickerActivity who){}
        Builder setTitle(int title){Trial.test(title==3);return this;}
        Builder setView(View v){view=v;return this;}
        Builder setPositiveButton(int id,Click callback){Trial.test(id==1);yes=callback;return this;}
        Builder setNegativeButton(int id,Click callback){Trial.test(id==0);no=callback;return this;}
        Builder setOnCancelListener(Cancel callback){stop=callback;return this;}
        void show(){Trial.test(current==null&&view!=null&&yes!=null&&no!=null&&stop!=null);current=this;}
    }
    public void dismiss(){current=null;}
}''',
'Trial':'''import java.util.*;
import com.sevtinge.hyperceiler.model.data.*;
import static com.sevtinge.hyperceiler.common.utils.PrefsBridge.*;
import static java.util.Objects.equals;
public class Trial {
    static final String KEY="prefs_key_home_title_title_icontitlecustomization";
    static final String SIBLING="org.dialog.plus฿Other฿ABCDE";
    static AppData fixture(){
        AppData d=new AppData();d.packageName="org.dialog";d.label="Original";return d;
    }
    static void test(boolean good){if(!good)throw new AssertionError();}
    static String title(){
        test(data.contains(SIBLING));
        String value=null;
        for(String row:data)if(row.startsWith("org.dialog฿")){
            test(value==null);value=row.substring(row.indexOf("฿")+1,row.lastIndexOf("฿"));
        }
        return value;
    }
    static void edit(SubPickerActivity picker,String before,String input,int button){
        picker.show();
        var dlg=AlertDialog.current;
        test(dlg.view.input.getText().equals(before));
        if(input!=null)dlg.view.input.setText(input);
        var dialog=new AlertDialog();
        if(button==1)dlg.yes.click(dialog,button);else if(button==0)dlg.no.click(dialog,button);else dlg.stop.cancel(dialog);
        test(AlertDialog.current==null);
    }
    public static void main(String[] args){
        data.add(SIBLING);
        var d=fixture();
        var screen=new SubPickerActivity(d);
        edit(screen,"Original","  First  ",1);
        test(title().equals("First")&&writes==1);
        test(screen.mAppListAdapter.mAppName.getText().equals("First"));
        test(screen.search("First")==1);
        edit(screen,"First",null,1);
        System.out.println("repeat confirm stored="+title()+" writes="+writes+" appLabel="+d.label);
        test(title().equals("First")&&writes==1&&d.label.equals("Original"));
        edit(screen,"First"," \\t ",1);
        edit(screen,"First","Cancel",0);edit(screen,"First","Back",2);
        test(title().equals("First")&&writes==1);
        edit(screen,"First","New฿Name",1);
        test(title().equals("New฿Name")&&writes==2);
        test(d.label.equals("Original")&&screen.search("Original")==1&&screen.search("NEW฿NAME")==1&&screen.search("First")==0);
        screen=new SubPickerActivity(fixture());
        test(screen.mAppListAdapter.mAppName.getText().equals("New฿Name"));
        edit(screen,"New฿Name",null,1);test(writes==2);
        edit(screen,"New฿Name","Original",1);
        test(writes==3&&title()==null&&screen.search("New฿Name")==0);
        test(screen.mAppListAdapter.mAppName.getText().equals("Original"));
        edit(screen,"Original",null,1);test(writes==3);
        test(data.equals(Set.of(SIBLING)));
        String bound="文".repeat(510)+"🏠";
        edit(screen,"Original",bound+"Z",1);
        test(title().equals(bound));
        String legacy="x".repeat(1100);
        com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.os4=false;
        edit(screen,bound,legacy,1);
        test(title().equals(legacy));
        com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.os4=true;
        int oldWrites=writes;
        edit(screen,legacy,null,1);
        test(writes==oldWrites && title().equals(legacy));
        edit(screen,legacy,"a".repeat(511)+"🏠",1);
        test(title().equals("a".repeat(511)));
        screen.mKey="other";
        screen.show();
        test(AlertDialog.current.view.input.getFilters().length==1);
        AlertDialog.current.no.click(new AlertDialog(),0);
        System.out.println("PASS OS4 title length, UTF-16 pair, old records, prefill and other editors");
        System.out.println("PASS actual dialog callbacks and prefill, trims, cancel, same-page repeat, reopen, searches and reset");
    }
}'''
}


def main():
    core = ROOT / 'library/core/src/main/java/com/sevtinge/hyperceiler'
    generated = capture((core / 'model/adapter/AppDataAdapter.java').read_text('utf8'),
                        (core / 'sub/SubPickerActivity.java').read_text('utf8'))
    with tempfile.TemporaryDirectory() as directory:
        temp = Path(directory)
        for name, body in {**STUBS, **generated}.items():
            (temp / (name + '.java')).write_text(body, encoding='utf-8')
        for rel in ('model/data/AppEditManager.java', 'model/data/AppData.java', 'callback/IEditCallback.java'):
            shutil.copyfile(core / rel, temp / Path(rel).name)
        subprocess.run(['javac', '--release', '17', '-sourcepath', 'empty', '-encoding', 'UTF-8',
                        '-d', '.', *(p.name for p in temp.glob('*.java'))], cwd=temp, check=True)
        subprocess.run(['java', '-cp', '.', 'Trial'], cwd=temp, check=True)


if __name__ == '__main__':
    main()
