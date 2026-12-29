# SPDX-License-Identifier: AGPL-3.0-or-later
"""用 Python 3 和 JDK 17 以上版本检查 OS4 设置状态。可选参数为项目根目录。"""
import re
import subprocess
import sys
import tempfile
from pathlib import Path
from xml.etree import ElementTree

root = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parents[2]
package = Path('java/com/sevtinge/hyperceiler')
common = root/'library/common/src/main'/package/'common/utils'
source = common/'Os4FeatureStatus.java'
text = source.read_text('utf-8')

# 直接读取分组，不依赖外部台账。每个分支都要有单独的中文说明。
cases = list(re.finditer(r'(?m)^[ \t]*case\s+"([^"]+)"\s*:', text))
assert cases and len(cases) == len(re.findall(r'(?m)^[ \t]*case\b', text)), '存在无法识别的设置分支'
groups = {}
for case in cases:
    key = case[1]
    assert key not in groups, '重复的设置键 ' + key
    previous = text[:case.start()].splitlines()[-1].strip()
    assert re.match(r'//.*[\u3400-\u9fff]', previous), '缺少紧邻的中文注释 ' + key
    result = re.search(r'(?m)^[ \t]*return\s+(\w+)\s*;', text[case.end():])
    assert result and result[1] in ('HIDDEN', 'PARTIAL', 'TABLET_ONLY', 'FOLD_ONLY', 'NATIVE_HAPTIC', 'GALLERY_NATIVE', 'NATIVE_DOUBLE_PRESS', 'NATIVE_AOD_TIME', 'NATIVE_AOD_AON', 'NATIVE_TAPLUS', 'NATIVE_RECORDER', 'NATIVE_THEME_IMPORT', 'LEGACY_USB', 'LEGACY_RESIZE', 'LEGACY_HOME', 'LEGACY_CAMERA', 'LEGACY_RECORDER'), '分组不明确 ' + key
    groups[key] = result[1]
assert set(groups.values()) == {'HIDDEN', 'PARTIAL', 'TABLET_ONLY', 'FOLD_ONLY', 'NATIVE_HAPTIC', 'GALLERY_NATIVE', 'NATIVE_DOUBLE_PRESS', 'NATIVE_AOD_TIME', 'NATIVE_AOD_AON', 'NATIVE_TAPLUS', 'NATIVE_RECORDER', 'NATIVE_THEME_IMPORT', 'LEGACY_USB', 'LEGACY_RESIZE', 'LEGACY_HOME', 'LEGACY_CAMERA', 'LEGACY_RECORDER'}
xml_keys = {e.get('{http://schemas.android.com/apk/res/android}key')
            for module in ('app', 'library/core', 'library/common', 'library/libhook')
            for f in (root/module/'src/main/res/xml').glob('*.xml') for e in ElementTree.parse(f).iter()}
assert not groups.keys() - xml_keys, '找不到 XML 设置项 ' + str(groups.keys() - xml_keys)

# 核对搜索保留原文、过滤旧索引并在显示时标注。重建页面后必须再次应用状态。
search = root/'app/src/main'/package/'search'
helper = (search/'SearchHelper.java').read_text('utf-8')
adapter = (search/'SearchResultAdapter.java').read_text('utf-8')
assert 'Os4FeatureStatus.isExcludedFromIndex(keyAttr)' in helper and 'Os4FeatureStatus.isHidden(item.key)' in helper and 'mod.title = modTitle;' in helper
assert 'Os4FeatureStatus.isHidden(' in adapter and 'Os4FeatureStatus.display(ad.key)' in adapter
recommend = (root/'library/core/src/main'/package/'prefs/RecommendPreference.java').read_text('utf-8')
assert 'Os4FeatureStatus.isHidden(' in recommend and 'Os4FeatureStatus.display(' in recommend
app = (search.parent/'Application.java').read_text('utf-8')
assert 'Os4FeatureStatus.initialize((int) getHyperOSVersion() == 4,' in app
assert 'DeviceTypeUtils::isFoldable' in app and 'DeviceHelper.Miui.isPad()' in app
assert 'settings_is_support_haptic_new_feature' in app and 'sys.haptic.slide_version' in app
for binding in (adapter, recommend):
    assert binding.count('Os4FeatureStatus.display(')==1 and 'display.selectable' in binding
    assert 'display.label(' in binding and 'Os4FeatureStatus.isUnavailable(' not in binding
assert groups['prefs_key_camera_settings_track_eyes']=='LEGACY_CAMERA'
assert groups['prefs_key_sound_recorder_disable_ai_watermark']=='LEGACY_RECORDER'
for key in ('home_recent_show_launch_alpha','home_drawer_blur_super_radius','drawer_background_blur_degree',
            'home_dock_bg_all_app','home_title_download_animation','home_big_folder_item_max_count'):
    assert groups['prefs_key_'+key]=='LEGACY_HOME'
for key in ('home_recent_show_memory_info','home_recent_task_view_height','home_drawer_hide_search'):
    assert groups.get('prefs_key_'+key)!='LEGACY_HOME'
for key in ('mediaeditor_unlock_aigc','theme_manager_force_video_wallpaper_loop','notes_disable_ai_watermark',
            'camera_black_leica','mediaeditor_custom_watermark','theme_manager_unlock_ai_wallpaper',
            'voicetrigger_accuracy_percent','security_center_privacy_thumbnail_blur','security_center_power_saver'):
    assert groups['prefs_key_'+key]=='PARTIAL'

assert 'prefs_key_secutity_center_battery_show_more_info' not in groups
for key in (
    'home_dock_unlock_style',
    'system_ui_unlock_all_focus',
    'system_framework_allow_manage_all_notifications',
    'calendar_unlock_subscription',
    'disable_mishare_auto_off',
    'various_fuck_xlDownload',
    'miui_package_installer_apk_info',
    'camera_unlock_4k60',
    'camera_cloud_watermark',
    'mediaeditor_unlock_cloud_custom_photo',
):
    assert groups['prefs_key_'+key]=='PARTIAL'
for key in (
    'downloads_ui_always_show_link',
    'system_framework_freeform_sticky',
    'system_framework_freeform_count',
    'home_other_portrait_reverse',
    'system_framework_bypass_force_mi_appstore',
    'system_framework_market_use_detailmini',
    'system_framework_bypass_force_downloadui',
    'system_framework_native_file_picker',
    'security_center_disable_offline_info_manager',
    'security_center_remove_low_battery_reminder',
    'security_center_game_performance_wild_mode',
    'contacts_business_hall_ad_block',
    'contacts_disable_offline_info_manager',
    'various_theme_disable_ads',
    'remotecontroller_disable_ad',
    'photopicker_disable_reroute',
):
    assert groups['prefs_key_'+key]=='PARTIAL'
for key in ('system_ui_unlock_clipboard','system_framework_freeform_bubble'):
    assert 'prefs_key_'+key not in groups
assert 'NATIVE_HAPTIC' == groups['prefs_key_system_settings_novelty_haptic']
assert sum(v=='TABLET_ONLY' for v in groups.values())==17
assert 'new Os4AppCapabilities(this)' in app
assert sum(v=='GALLERY_NATIVE' for v in groups.values())==6
assert sum(v=='FOLD_ONLY' for v in groups.values())==3
base = (common.parent/'base/BasePreferenceFragment.java').read_text('utf-8')
assert base.index('Os4FeatureStatus.apply(getPreferenceScreen())') < base.index('super.onViewCreated(')
reset = (common/'PrefsConfigurator.java').read_text('utf-8')
assert 'performReset(fragment, xmlResId);' in reset.split('void reset(')[1].split('}')[0]
reload = reset.split('void performReset(')[1].split('}')[0]
assert reload.index('fragment.addPreferencesFromResource(') < reload.index('Os4FeatureStatus.apply(')

# 只模拟界面属性，任何额外持久化依赖均会使编译失败。
files = {
'fan/preference/R.java': '''package fan.preference;
public class R {
 public static class layout {
  public static final int miuix_preference_widget_seekbar_compat_no_title=1;
  public static final int miuix_preference_widget_seekbar_compat=2;
 }
}''',
'android/text/TextUtils.java': '''package android.text;
public class TextUtils {
 public static boolean isEmpty(CharSequence s){return s==null||s.length()==0;}
 public static CharSequence concat(CharSequence... s){return String.join("",s);}
}''',
'androidx/preference/Preference.java': '''package androidx.preference;
public class Preference {
 public boolean enabled=true, selectable=true;
 public String dependency="开关";
 public int layout=1;
 public String getDependency(){return dependency;}
 public void setDependency(String key){dependency=key;}
 public int getLayoutResource(){return layout;}
 public void setLayoutResource(int id){layout=id;}
 public void setEnabled(boolean value){if(enabled!=value){enabled=value;changes++;}}
 public void setSelectable(boolean value){if(selectable!=value){selectable=value;changes++;}}
 public int changes; public String key; public CharSequence title; public boolean visible=true, single=true;
 public String getKey(){return key;}
 public CharSequence getTitle(){return title;}
 public boolean isVisible(){return visible;}
 public void setTitle(CharSequence value){title=value;changes++;}
 public void setVisible(boolean value){visible=value;changes++;}
 public void setSingleLineTitle(boolean value){single=value;changes++;}
}''',
'androidx/preference/PreferenceGroup.java': '''package androidx.preference;
public class PreferenceGroup extends Preference {
 public final java.util.List<Preference> rows=new java.util.ArrayList<>();
 public int getPreferenceCount(){return rows.size();}
 public Preference getPreference(int i){return rows.get(i);}
}''',
'Check.java': '''import androidx.preference.*;
import com.sevtinge.hyperceiler.common.utils.Os4FeatureStatus;
import static com.sevtinge.hyperceiler.common.utils.Os4FeatureStatus.*;
class Check {
 static final String MARK="部分功能可用";
 static void check(String key,boolean hidden,boolean partial,boolean blocked){
  var row=display(key);
  assert row.selectable==!blocked && isUnavailable(key)==blocked:key;
  assert row.label("示例").toString().contentEquals(label(key,"示例")):key;
  assert isHidden(key)==hidden && isPartial(key)==partial:key;
  assert label(key,null)==null && label(key,"").length()==0:key;
  var title=label(key,"示例").toString();
  assert title.contains("示例") && title.contains(MARK)==partial:key;
  assert title.equals(label(key,title).toString()):key;
  assert title.contains("OS4不适用")==blocked:key;
  if(!partial&&!blocked) assert title.equals("示例"):key;
  var root=new PreferenceGroup(); var inner=new PreferenceGroup(); root.rows.add(inner);
  var p=new Preference(); p.key=key; p.title="示例"; inner.rows.add(p);
  var old=new Preference(); old.key=key; old.visible=false; old.title="已隐藏"; root.rows.add(old);
  var empty=new Preference(); empty.key=key; inner.rows.add(empty);
  apply(root); int changes=p.changes;
  // 实际列表适配器会让仍有依赖的禁用项随绑定消失。
  if(p.getDependency()!=null&&!p.enabled)p.setVisible(false);
  assert (p.getDependency()==null)==blocked && p.layout==(blocked?2:1):key;
  assert p.visible==!hidden:key;
  apply(root);
  assert changes==p.changes && empty.single && empty.changes==(blocked?2:hidden?1:0):key;
  assert old.visible==blocked && p.visible==!hidden && empty.visible==!hidden : key;
  assert empty.title==null && title.contentEquals(p.title) && p.single==!(partial||blocked):key;
  assert p.enabled==!blocked && p.selectable==!blocked && old.enabled==!blocked:key;
  assert root.rows.size()==2 && inner.rows.size()==2:key;
 }
 public static void main(String[] args){
  // 首次查询通过后立即改变能力，验证同一行的标题与点击状态不会取到两次不同的结果。
  int[] calls={0};
  Os4FeatureStatus.initialize(true,()->false,()->false,()->false,state->++calls[0]==1);
  var row=display("prefs_key_home_drawer_blur");
  assert !row.selectable && row.label("抽屉").toString().equals("抽屉（OS4不适用）") && calls[0]==1;
  assert display("prefs_key_home_drawer_blur").selectable && calls[0]==2;
  // 同一键覆盖旧系统、直板机、平板、折叠屏，以及原生触感可用与不可用的组合。
  for(int flags=0;flags<65536;flags++){
   boolean on=(flags&1)!=0, tablet=(flags&2)!=0, fold=(flags&4)!=0, haptic=(flags&8)!=0;
   final int bits=flags>>4;
   Os4FeatureStatus.initialize(on,()->tablet,()->fold,()->haptic,state->(bits&(1<<(state-6)))!=0);
   assert hideReadOnlyEntry("prefs_key_home_drawer_blur")==(on&&(tablet||fold||(bits&512)==0));
   String nav="prefs_key_system_framework_mipad";
   assert !isHidden(nav) && !isUnavailable(nav) && !isPartial(nav);
   assert label(nav,label(nav,"平板设置")).toString().equals(on&&!tablet?"平板设置（OS4不适用）":"平板设置");
   apply(null);check(null,false,false,false);check("",false,false,false);check("prefs_key_unknown_test",false,false,false);
   for(String arg:args){
    var entry=arg.split("=",2);
    String state=entry[1];
    assert isExcludedFromIndex(entry[0])==(on&&state.equals("HIDDEN"));
    check(entry[0],on&&(state.equals("HIDDEN")||(state.equals("NATIVE_HAPTIC")&&haptic)
      ||(state.equals("NATIVE_DOUBLE_PRESS")&&(bits&2)!=0)
      ||(state.equals("NATIVE_AOD_TIME")&&!tablet&&!fold&&(bits&4)!=0)
      ||(state.equals("NATIVE_AOD_AON")&&(bits&8)!=0)
      ||(state.equals("NATIVE_TAPLUS")&&!tablet&&!fold&&(bits&16)!=0)
      ||(state.equals("NATIVE_RECORDER")&&(bits&32)!=0)
      ||(state.equals("NATIVE_THEME_IMPORT")&&(bits&64)!=0)),
      on&&state.equals("PARTIAL"),on&&((state.equals("TABLET_ONLY")&&!tablet)||(state.equals("FOLD_ONLY")&&!fold)
      ||(state.equals("GALLERY_NATIVE")&&(bits&1)!=0)
      ||(state.equals("LEGACY_USB")&&(bits&128)!=0)
      ||(state.equals("LEGACY_RESIZE")&&(bits&256)!=0)
      ||(state.equals("LEGACY_CAMERA")&&(bits&1024)!=0)
      ||(state.equals("LEGACY_RECORDER")&&(bits&2048)!=0)
      ||(state.equals("LEGACY_HOME")&&!tablet&&!fold&&(bits&512)!=0)));
   }
  }
 }
}'''}
with tempfile.TemporaryDirectory() as tmp:
    for name, body in files.items():
        path = Path(tmp, name)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(body, encoding='utf-8')
    subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',tmp,source.resolve(),*files],cwd=tmp,check=True)
    subprocess.run(['java','-ea','-cp',tmp,'Check',*(k+'='+v for k,v in groups.items())],cwd=tmp,check=True)
print('通过六万五千五百三十六组系统及硬件条件，核对设置、搜索、推荐和重建。规则数',len(groups))
