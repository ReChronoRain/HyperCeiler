# SPDX-License-Identifier: AGPL-3.0-or-later
"""JDK 17+. Compile production VariousFragment with the actual InputMethodConfig.
No Android services or data. Pass an alternate repository root as the first argument.
"""
from pathlib import Path
import tempfile,subprocess,sys
R=Path(sys.argv[1]).resolve() if len(sys.argv)>1 else Path(__file__).resolve().parents[2]
FQ='com.sevtinge.hyperceiler.'
UI='library/core/src/main/java/com/sevtinge/hyperceiler/hooker/VariousFragment.java'
LIB='library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/appbase/input/InputMethodConfig.java'
stubs={
'android.content.Intent':'public Intent(Object a,Class<?> c){} public void putExtra(String k,Object v){}',
'android.content.SharedPreferences':'''
 public String getString(String k,String d){return PrefsBridge.getString(k,d);}
 public boolean getBoolean(String k,boolean d){return PrefsBridge.getBoolean(k,d);}
 public java.util.Set<String> getStringSet(String k,java.util.Set<String> d){return d;}
''',
'androidx.preference.Preference':'''
 public boolean visible=true,persistent=true;public String key; public static int summaries;
 public String getKey(){return key;} public void setVisible(boolean v){visible=v;}
 public boolean isPersistent(){return persistent;} public void setPersistent(boolean b){persistent=b;}
 public interface Change {boolean call(Preference p,Object v);}
 public interface Click {boolean call(Preference p);}
 public Change change;
 public void setOnPreferenceChangeListener(Change f){change=f;}
 public void setOnPreferenceClickListener(Click f){}
 public void setSummary(Object v){summaries++;}
''',
'androidx.preference.SwitchPreference extends Preference':'public void setChecked(boolean v){}',
'fan.preference.DropDownPreference extends androidx.preference.Preference':'''
 public String value;public static boolean fail;
 public void setValue(String v){if(fail)throw new IllegalArgumentException();
    value=v;if(persistent)PrefsBridge.putString(key,v);}
 public String getValue(){return value;}
 public int findIndexOfValue(String v){return 0;}
 public CharSequence[] getEntries(){return null;}
''',
FQ+'libhook.utils.api.DeviceHelper':'public static class System{public static boolean hyper=true;public static boolean isHyperOSVersion(float v){return hyper&&v==4f;} public static boolean isMoreSmallVersion(int i,float f){return false;}}',
FQ+'libhook.utils.api.ThreadPoolManager':'public static ThreadPoolManager getInstance(){throw new AssertionError();} public void submit(Runnable r){throw new AssertionError();}',
FQ+'libhook.utils.hookapi.tool.AppsTool':'public static void killApps(String... args){throw new AssertionError();}',
FQ+'sub.SubPickerActivity':'public static final int IME_MODE=1;',
FQ+'utils.PackagesUtils':'public static String getAppLabel(Object c,String k){throw new AssertionError();}',
FQ+'core.R':'public static class xml{public static int various;} public static class string{public static int various_unlock_ime_apps_desc,various_input_method_apps_count;}',
FQ+'common.log.XposedLog':'',
FQ+'common.utils.PrefsBridge':'''
 public static java.util.Map<String,Object> data=new java.util.HashMap<>();public static int writes;
 static String key(String k){return k.startsWith("prefs_key_")?k.substring(10):k;}
 public static String getString(String k,String d){return (String)data.getOrDefault(key(k),d);}
 public static boolean getBoolean(String k){return getBoolean(k,false);}
 public static boolean getBoolean(String k,boolean d){return (boolean)data.getOrDefault(key(k),d);}
 public static java.util.Set<String> getStringSet(String k){return java.util.Set.of();}
 public static void putString(String k,String v){data.put(key(k),v);writes++;}
''',
FQ+'common.utils.PrefsDataStore':'''
 public int writes;
 public void putString(String key,String value){writes++;}
 public void putBoolean(String key,boolean value){writes++;}
 public String getString(String key,String fallback){return PrefsBridge.getString(key,fallback);}
''',
FQ+'dashboard.DashboardFragment':'''
 public boolean failInflation;
 public com.sevtinge.hyperceiler.common.utils.PrefsDataStore store=new com.sevtinge.hyperceiler.common.utils.PrefsDataStore();
 public DashboardFragment getPreferenceManager(){return this;}
 public com.sevtinge.hyperceiler.common.utils.PrefsDataStore getPreferenceDataStore(){return store;}
 public void setPreferenceDataStore(com.sevtinge.hyperceiler.common.utils.PrefsDataStore value){store=value;}
 public void setPreferencesFromResource(int id,String key){
   if(store!=null){
     if(!"custom".equals(store.getString("saved","")))throw new AssertionError();
     store.putString("missing","0");store.putBoolean("missingSwitch",false);
   }
   if(failInflation)throw new IllegalArgumentException();
 }
 public int getPreferenceScreenResId(){return 0;} public void initPrefs(){} public void onResume(){}
 public Object getContext(){return this;} public Object getActivity(){return this;}
 public void startActivity(Object i){throw new AssertionError();}
 public void setFuncHint(Object p,int k){} public String getString(int i,Object... args){return "";}
 public android.content.SharedPreferences getSharedPreferences(){return new android.content.SharedPreferences();}
 @SuppressWarnings("unchecked")
 public <T extends androidx.preference.Preference>T findPreference(String k){
   String a=k.substring(10);var item=new androidx.preference.SwitchPreference();item.key=k;
   if(a.endsWith("_style")||a.contains("nav_bar_layout")){
      var d=new fan.preference.DropDownPreference();d.key=k;
      d.value=PrefsBridge.getString(k,a.endsWith("_start")?"back":a.endsWith("_end")?"ime_switcher":null);
      return (T)d;
   }return (T)item;
 }
'''
}
test='''
package com.sevtinge.hyperceiler.hooker;
import com.sevtinge.hyperceiler.libhook.appbase.input.InputMethodConfig;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import static com.sevtinge.hyperceiler.libhook.appbase.input.InputMethodConfig.*;
import androidx.preference.Preference;
import fan.preference.DropDownPreference;
public class Verify {
 static void check(boolean b){if(!b)throw new AssertionError();}
 static void sample(String mode,boolean mi,boolean aosp,String handle){
  var data=PrefsBridge.data;data.clear();PrefsBridge.writes=0;Preference.summaries=0;
  if(mode!=null)data.put(PREF_IME_STYLE,mode);
  if(mi)data.put("various_unlock_ime",true);
  if(aosp)data.put("various_aosp_ime",true);
  if(handle!=null)data.put(PREF_AOSP_IME_NAV_BAR_LAYOUT_HANDLE,handle);
  var before=java.util.Map.copyOf(data);
  String layout=getAospImeNavBarLayoutHandle();int style=getImeStyle();
  var f=new VariousFragment();f.initPrefs();f.onResume();f.onResume();
  check(data.equals(before)&&PrefsBridge.writes==0&&style==getImeStyle());
  check(Preference.summaries==2&&f.mImeStyle.isPersistent()&&f.mImeStyle.getValue().equals(""+style));
  check(f.mShowAllImeList.visible==(style==1)&&f.mAospImeNavBarLayoutEnd.visible==(style==2));
  check(getAospImeNavBarLayoutHandle().equals(layout));
  var l=f.mAospImeNavBarLayoutStart;var r=f.mAospImeNavBarLayoutEnd;
  check(l.change.call(l,l.value)&&r.change.call(r,r.value)&&PrefsBridge.writes==0);
  check(getAospImeNavBarLayoutHandle().equals(layout));
  check(l.change.call(l,"ime_switcher"));l.setValue("ime_switcher");
  check(getAospImeNavBarLayoutHandle().equals("ime_switcher[70AC];home_handle;ime_switcher[70AC]"));
  check(r.change.call(r,"back"));r.setValue("back");
  check(getAospImeNavBarLayoutHandle().equals("ime_switcher[70AC];home_handle;back[70AC]"));
  check(PrefsBridge.writes==4);
 }
 static void inflation(){
  PrefsBridge.data.put("saved","custom");
  var f=new VariousFragment();
  int xml=f.getPreferenceScreenResId();
  var original=f.store;
  f.setPreferencesFromResource(xml,null);
  check(original==f.store && original.writes==0);
  f.store.putBoolean("userEdit",true);
  f.store.putString("userValue","2");
  check(original.writes==2);
  f.failInflation=true;
  try{f.setPreferencesFromResource(xml,null);throw new AssertionError();}
  catch(IllegalArgumentException expected){check(original==f.store && original.writes==2);}
  f.failInflation=false;
  f.setPreferencesFromResource(xml+1,null);
  check(original.writes==4);
  com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.hyper=false;
  f.setPreferencesFromResource(xml,null);
  check(original.writes==6);
  com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.hyper=true;
  f.store=new com.sevtinge.hyperceiler.common.utils.PrefsDataStore(){};
  var alt=f.store;
  f.setPreferencesFromResource(xml,null);
  check(f.store==alt && alt.writes==2);
  f.store=null;
  f.setPreferencesFromResource(xml,null);
  check(f.store==null);
 }
 public static void main(String[] args){
  inflation();
  for(String h:new String[]{null,"","legacy-custom"})for(String m:new String[]{null,"","0","1","2","bad"})
   for(int b=0;b<4;b++)sample(m,(b&1)!=0,(b&2)!=0,h);
  var f=new VariousFragment();DropDownPreference.fail=true;
  try{f.initPrefs();throw new AssertionError();}catch(IllegalArgumentException expected){check(f.mImeStyle.isPersistent());}
  System.out.println("PASS XML defaults, explicit edits, store restoration, older OS, 72 style/legacy/handle cases, repeated resume, unchanged selection, both endpoint edits, persistence after error");
 }
}
'''
def main():
 with tempfile.TemporaryDirectory() as work:
  d=Path(work)
  for decl,body in stubs.items():
   pkg,cls=decl.split(' ')[0].rsplit('.',1)
   (d/(cls+'.java')).write_text(f'package {pkg};import {FQ}common.utils.PrefsBridge;public class {decl[len(pkg)+1:]}'+'{'+body+'}',encoding='utf8')
  for a in ('Nullable','NonNull'):
   (d/(a+'.java')).write_text(f'package androidx.annotation; public @interface {a} '+'{}',encoding='utf8')
  (d/'Verify.java').write_text(test,encoding='utf8')
  subprocess.run(['javac','-encoding','UTF-8','-d',d,R/UI,R/LIB,*d.glob('*.java')],check=True)
  subprocess.run(['java','-cp',d,FQ+'hooker.Verify'],check=True)
if __name__=='__main__':main()
