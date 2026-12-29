#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Compile the actual settings fragments in a temporary host with only synthetic labels and in-memory destinations."""
from pathlib import Path
import tempfile, os, subprocess, sys
BASE=Path(__file__).resolve().parents[2]/'library/core/src/main/java/com/sevtinge/hyperceiler/hooker'
SRC={
'android.net.Uri':'''public record Uri(String text){public static Uri parse(String raw){return new Uri(raw);}}''',
'android.content.Intent':'''import android.net.Uri;
import java.util.*;
public class Intent{
  public static final String ACTION_VIEW="view",CATEGORY_BROWSABLE="browser",CATEGORY_DEFAULT="default";
  public final Set<String> cats=new HashSet<>();public Class<?> dest;
  public String key;public int mode=-1;public Uri uri;
  public Intent(String a,Uri u){assert a.equals(ACTION_VIEW);uri=u;}
  public Intent(Context c,Class<?> dest){this.dest=dest;}
  public Intent addCategory(String c){cats.add(c);return this;}
  public void putExtra(String k,int m){assert k.equals("mode");mode=m;}
  public void putExtra(String k,String v){assert k.equals("key");key=v;}
}''',
'android.content.pm.ResolveInfo':'''public class ResolveInfo{
 public static class Info{public String packageName;}
 public Info activityInfo;
 public CharSequence label;public int count;
 public ResolveInfo(String p,CharSequence v){if(p!=null){activityInfo=new Info();activityInfo.packageName=p;}label=v;}
 public CharSequence loadLabel(PackageManager pm){count++;pm.labels++;return label;}
}''',
'android.content.pm.PackageManager':'''import java.util.*;
import android.content.Intent;
public class PackageManager{
 public static final int MATCH_ALL=2, MATCH_DEFAULT_ONLY=4;
 public List<ResolveInfo> http,https;
 public int queries,labels;
 public boolean throwsForSecure;
 public List<ResolveInfo> queryIntentActivities(Intent i,int flags){
   queries++;assert flags==6 && i.cats.equals(Set.of("browser","default"));
   if(i.uri.text().equals("http:"))return http;
   assert i.uri.text().equals("https:");
   if(throwsForSecure) throw new IllegalStateException();
   return https;
 }
}''',
'android.content.Context':'''import android.content.pm.PackageManager;
public final class Context {
 public PackageManager pm=new PackageManager();
 public PackageManager getPackageManager(){return pm;}
 public String getPackageName(){return "synthetic.self";}
 public Object getMainLooper(){return null;}
 public String getString(int id){return "automatic";}
}''',
'android.text.TextUtils':'public class TextUtils {public static boolean isEmpty(CharSequence s){return s==null||s.length()==0;}}',
'android.os.Bundle':'public class Bundle{public void putString(String k,String v){}}',
'android.os.Handler':'public class Handler{public static int calls;public Handler(Object looper){calls++;}}',
'androidx.preference.Preference':'''public class Preference{
 public interface Click{boolean click(Preference p);}
 public String key;public Click onClick;
 public String getKey(){return key;}
 public void setOnPreferenceClickListener(Click c){onClick=c;}
 public void addPreference(Preference p){}
}''',
'androidx.preference.SwitchPreference':'public class SwitchPreference extends Preference{}',
'fan.preference.DropDownPreference':'''public class DropDownPreference extends androidx.preference.Preference{
 public CharSequence[] entries,values;public String value="fixed.selected";public int writes;
 public String getValue(){return value;}
 public void setValue(String v){writes++;value=v;}
 public void setEntries(CharSequence[] a){entries=a;}
 public void setEntryValues(CharSequence[] a){values=a;}
}''',
'com.sevtinge.hyperceiler.prefs.RecommendPreference':'''public class RecommendPreference extends androidx.preference.Preference{
 public static int adds;
 public RecommendPreference(android.content.Context c){}
 public void addRecommendView(Object v,Object n,Class<?> cl,android.os.Bundle b,int t){adds++;}
}''',
'com.sevtinge.hyperceiler.sub.SubPickerActivity':'public class SubPickerActivity{public static final int APP_OPEN_MODE=0,LAUNCHER_MODE=1,PROCESS_TEXT_MODE=4;}',
'com.sevtinge.hyperceiler.hooker.framework.DisplaySettings':'public class DisplaySettings{}',
'com.sevtinge.hyperceiler.core.R':'''public class R{
 public static class xml{public static int framework_other=1,aicr=2;}
 public static class string{public static int aicr_default_browser=3,system_framework_display_title=4,system_ui_display_use_aosp_screenshot=5;}
}''',
'com.sevtinge.hyperceiler.dashboard.DashboardFragment':'''import android.content.*;
import java.util.*;import androidx.preference.*;
public class DashboardFragment{
 public Context ctx=new Context();public Map<String,Preference> all=new HashMap<>();
 public int count=0;public Intent last;public int calls;
 public Context getContext(){return ctx;}
 public Context getActivity(){return ctx;}
 public Context requireContext(){return ctx;}
 public int getPreferenceScreenResId(){return 0;}
 public void initPrefs(){}
 public Preference getPreferenceScreen(){return new Preference();}
 public void startActivity(Intent i){calls++;last=i;}
 public String getString(int x){return ctx.getString(x);}
 @SuppressWarnings("unchecked") public <T extends Preference>T findPreference(String k){
   count++;
   return (T)all.computeIfAbsent(k, key->{
     Preference v=k.equals("prefs_key_aicr_browser")?new fan.preference.DropDownPreference():new SwitchPreference();
     v.key=k;return v;
   });
 }
}''',
'Smoke':'''import com.sevtinge.hyperceiler.hooker.AicrFragment;
import com.sevtinge.hyperceiler.hooker.framework.OtherSettings;
import com.sevtinge.hyperceiler.prefs.RecommendPreference;
import com.sevtinge.hyperceiler.sub.SubPickerActivity;
import android.content.pm.*;import java.text.Collator;import java.util.*;
public class Smoke {
 static ResolveInfo r(String k,CharSequence v){return new ResolveInfo(k,v);}
 static int total,labels;
 static void one(int n,boolean old,int pass){
    AicrFragment f=new AicrFragment();var pm=f.ctx.pm;
    var items=new ArrayList<ResolveInfo>();
    for(int i=0;i<n;i++)items.add(r("pkg."+i,new StringBuilder(new String[]{"甲","乙","Z","A","A","Ä","Å","aaa","浏览"}[(n-i)%9])));
    Collections.shuffle(items,new Random(123L+n));
    pm.http=new ArrayList<>(items);pm.https=new ArrayList<>(items);
    for(var nd:List.of(r(null,"missing"),r("android","system"),r("synthetic.self","self"),r("","empty"))){
        pm.http.add(nd);pm.https.add(nd);
    }
    pm.http.add(r("only.http","h"));pm.https.add(r("only.https","s"));
    for(var x:items)pm.http.add(r(x.activityInfo.packageName,"ignored"));
    var expected=new ArrayList<>(items);var collator=Collator.getInstance(Locale.getDefault());
    expected.sort((a,b)->collator.compare(a.label.toString(),b.label.toString()));
    for(int loops=0;loops<2;loops++){
       f.initPrefs();var v=(fan.preference.DropDownPreference)f.all.get("prefs_key_aicr_browser");
       assert v.writes==0 && v.getValue().equals("fixed.selected") && pm.queries==2*(loops+1);
       assert v.entries.length==n+1&&v.values.length==n+1;
       assert v.entries[0].equals("automatic")&&v.values[0].equals("");
       for(int i=0;i<n;i++){
          var a=expected.get(i);
          assert v.entries[i+1]==a.label && v.values[i+1].equals(a.activityInfo.packageName);
          if(!old)assert a.count==loops+1;
       }
       if(!old)assert pm.labels==n*(loops+1);
       for(var x:items)x.label=new StringBuilder(x.label.toString());
    }
    total+=n*2;labels+=pm.labels;
    pm.throwsForSecure=true;f.initPrefs();
    var v=(fan.preference.DropDownPreference)f.all.get("prefs_key_aicr_browser");
    assert v.writes==0 && v.values.length==1;
    pm.throwsForSecure=false;pm.http=null;v.value="";f.initPrefs();
    assert v.entries.length==1&&v.getValue().equals("");
 }
 public static void main(String[] args){
    boolean old=args.length>0&&args[0].equals("old");
    for(Locale locale:List.of(Locale.US,Locale.CHINA,Locale.GERMANY)){
       Locale.setDefault(locale);
       for(int n:new int[]{0,1,2,12,64})one(n,old,0);
    }
    if(!old){
       var f=new AicrFragment();var pm=f.ctx.pm;
       pm.http=List.of(r("pkg.missing",null),r("pkg.named","name"));pm.https=pm.http;
       f.initPrefs();var v=(fan.preference.DropDownPreference)f.all.get("prefs_key_aicr_browser");
       assert Arrays.asList(v.entries).contains("pkg.missing") && pm.labels==2;
    }
    var o=new OtherSettings();o.initPrefs();
    assert android.os.Handler.calls==(old?1:0)&&o.count==(old?6:5)&&RecommendPreference.adds==1;
    int i=0;
    for(String key:List.of("auto_start","clean_share","clean_open","clean_process_text","clipboard_whitelist")){
        var pref=o.all.get("prefs_key_system_framework_"+key+"_apps");assert pref!=null&&pref.onClick!=null;
        assert pref.onClick.click(pref)&&o.last.key.equals(pref.getKey())&&o.last.mode==new int[]{1,0,0,4,1}[i]&&o.last.dest==SubPickerActivity.class;
        assert o.calls==++i;
    }
    System.out.println("PASS selected="+total+" loadLabel="+labels+" handlers="+android.os.Handler.calls+" lookups="+o.count+" intents="+o.calls);
 }
}'''
}
def main():
    root=Path(sys.argv[1]) if len(sys.argv)>1 else BASE
    inputs=[root/'AicrFragment.java',root/('framework/OtherSettings.java' if (root/'framework/OtherSettings.java').exists() else 'OtherSettings.java')]
    with tempfile.TemporaryDirectory() as folder:
        out=Path(folder)
        for name,source in SRC.items():
            pkg,_,cl=name.rpartition('.')
            file=out/(cl+'.java')
            file.write_text((f'package {pkg};\n' if pkg else '')+source,'utf8')
        subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',out,*out.glob('*.java'),*inputs],check=True)
        subprocess.run(['java','-ea','-cp',out,'Smoke',*sys.argv[2:]],check=True)
if __name__=='__main__':main()
