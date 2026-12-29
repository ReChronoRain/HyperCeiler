# SPDX-License-Identifier: AGPL-3.0-or-later
"""Host checks for the real picker method and header resource. No account or device access.

Run with Python 3 and JDK 17+ from any directory. An optional source root overrides
the repository root inferred from tests/os4-apps. Uses synthetic scoped rows and
the dialog library's rule that choice lists replace the message panel.
"""
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as X
from pathlib import Path
src=(Path(sys.argv[1]) if len(sys.argv)>1 else Path(__file__).resolve().parents[2])/'library/core/src/main'
cls=src/'java/com/sevtinge/hyperceiler/utils/HotReloadDialogHelper.java'
layout=src/'res/layout/hot_reload_picker_heading.xml'
A='{http://schemas.android.com/apk/res/android}'
title='settings_hot_reload_pick_apps'
body=title+'_subtitle'
s=cls.read_text(encoding="utf-8")
method=s[s.index('    private static void showPickerOnMain'):s.index('    private static void showResultToast')]
d=X.parse(layout).getroot()
assert d.tag=='LinearLayout' and d.get(A+'orientation')=='vertical'
assert [t.tag for t in d]==['TextView']*2
assert [t.get(A+'text') for t in d]==['@string/'+title,'@string/'+body]
assert [t.get('style') for t in d]==['?android:attr/windowTitleStyle','?attr/dialogCommentTextAppearance']
assert d[0].get(A+'accessibilityHeading')=='true'
assert all(t.get(A+'singleLine')=='false' and t.get(A+'layout_height')=='wrap_content' and t.get(A+'textSize') is None for t in d)
assert method.count('.setCustomTitle(')==1 and method.count('.setMessage(')==1 and '.addHeaderView(' not in method
template="""import java.util.*;
class Host {
@interface NonNull {}
static void need(boolean b){if(!b)throw new AssertionError();}
static final class Activity {
 boolean closed;
 boolean isFinishing(){return closed;}
 boolean isDestroyed(){return false;}
 String getString(int res,Object... args){return "";}
}
static final class LayoutInflater {
 static LayoutInflater from(Object c){need(c==themed);return new LayoutInflater();}
 Object inflate(int id,Object parent,boolean attach){need(id==17&&!attach&&parent==null);return heading;}
}
static Object themed=new Object(),heading=new Object();
static class R {static class layout {static int hot_reload_picker_heading=17;}
 static class string {static int settings_hot_reload=1,settings_hot_reload_no_scoped_apps=2,
 settings_hot_reload_pick_apps=3,settings_hot_reload_pick_apps_subtitle=4,settings_hot_reload_action=5,
 settings_hot_reload_no_apps_selected=6,settings_hot_reload_batch_in_progress=7;}}
static class android {static class R {static class string {static int cancel=8,ok=9;}}}
static class Toast {static int LENGTH_SHORT; static Toast makeText(Activity a,Object label,int length){return new Toast();}void show(){}}
static class HotReloadManager {
 record ScopeApp(String id,boolean pref){String getDisplayName(){return id;}String getPackageName(){return id;}boolean isPreferred(){return pref;}}
 static void hotReloadPackages(Set<String> apps,java.util.function.Consumer<Object> cb){throw new AssertionError();}
}
static class ThreadUtils {static void postOnBackgroundThread(Runnable r){throw new AssertionError();}}
static void showResultToast(Activity a,LinkedHashSet<String> s,Object r){throw new AssertionError();}
interface DialogInterface {int BUTTON_POSITIVE=-1;}
interface Choice {void toggle(Object d,int i,boolean b);}
static AlertDialog visible;
static class AlertDialog {
 int title,message,positive,negative;
 boolean[] selected;String[] labels; Choice listener; Object custom;
 java.util.function.Consumer<Object> shown;
 void setOnShowListener(java.util.function.Consumer<Object> cb){shown=cb;}
 AlertDialog getButton(int id){return this;}
 void setOnClickListener(java.util.function.Consumer<Object> cb){}
 void dismiss(){}
 void show(){if(labels!=null)message=0;visible=this;if(shown!=null)shown.accept(this);}
 static class Builder {
  AlertDialog d=new AlertDialog();
  Builder(Activity a){}
  Object getContext(){return themed;}
  Builder setTitle(int i){d.title=i;return this;}
  Builder setMessage(int i){d.message=i;return this;}
  Builder setCustomTitle(Object o){d.custom=o;return this;}
  Builder setPositiveButton(int id,Object cb){d.positive=id;return this;}
  Builder setNegativeButton(int id,Object cb){d.negative=id;return this;}
  Builder setMultiChoiceItems(String[] labels, boolean[] selected,Choice cb){d.labels=labels;d.selected=selected;d.listener=cb;return this;}
  AlertDialog create(){return d;}
  void show(){d.show();}
 }
}
METHOD
public static void main(String[] args){
 Activity a=new Activity();a.closed=true;showPickerOnMain(a,List.of());need(visible==null);
 a.closed=false;showPickerOnMain(a,List.of());need(visible.title==1&&visible.message==2&&visible.positive==9&&visible.custom==null);
 for(int n:new int[]{1,2,9,40}){
  List<HotReloadManager.ScopeApp> rows=new ArrayList<>();
  for(int i=0;i<n;i++)rows.add(new HotReloadManager.ScopeApp("fake"+i,i==0));
  showPickerOnMain(a,rows);
  need(visible.labels.length==n&&visible.positive==5&&visible.negative==8);
  need(visible.custom==heading||visible.message==4);
  for(int i=0;i<n;i++){
   need(visible.labels[i].equals("fake"+i)&&visible.selected[i]==(i==0));
   visible.listener.toggle(null,i,i!=0);
   need(visible.selected[i]==(i!=0));
  }
 }
 System.out.println("empty, dismissed, 1/2/9/40 row index and header checks OK");
}
}"""
with tempfile.TemporaryDirectory() as tmp:
    work=Path(tmp)
    code=work/'Host.java'
    code.write_text(template.replace('METHOD',method),encoding='utf8')
    subprocess.run(['javac','-encoding','UTF-8','--release','17','-proc:none',str(code)],check=True)
    subprocess.run(['java','-cp',str(work),'Host'],check=True)
