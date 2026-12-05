package com.sevtinge.hyperceiler.libhook.rules.home.dock;
import android.content.ContentResolver;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Parcel;
import com.sevtinge.hyperceiler.libhook.provider.HomeLayoutPrefsSnapshot;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.base.BaseLoad;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
public class HyosEndpointTest {
 static final String DESCRIPTOR="android.view.IWindowManager";static int passes,failures;
 static void check(boolean b){if(!b)throw new AssertionError();}static void eq(Object a,Object b){if(!Objects.equals(a,b))throw new AssertionError(a+" != "+b);}
 static void set(String name,Object value){try{var f=HomeLayoutNativeEndpointOS4.class.getDeclaredField(name);f.setAccessible(true);f.set(null,value);}catch(Exception e){throw new AssertionError(e);}}
 static Object get(String name){try{var f=HomeLayoutNativeEndpointOS4.class.getDeclaredField(name);f.setAccessible(true);return f.get(null);}catch(Exception e){throw new AssertionError(e);}}
 static void reset(){set("cachedValues",null);BaseLoad.resetFrameworkForTest();set("combinedPublished",null);set("observing",false);set("paused",false);set("refreshEpoch",0L);set("refresher",new Thread());BaseHook.resetTestState();Binder.setCallingIdentityForTest(10100,42);PackageManager.packages=new String[]{"com.miui.home"};PackageManager.fail=false;ContentResolver.values=Map.of();ContentResolver.failure="";ContentResolver.afterSnapshot=()->{};ContentResolver.queries.set(0);ContentResolver.reads.set(0);}
 static void run(String name,Runnable r){reset();try{r.run();passes++;System.out.println("PASS "+name);}catch(Throwable e){failures++;System.out.println("FAIL "+name+" "+e);}}
 static HomeLayoutNativeEndpointOS4 endpoint(){return new HomeLayoutNativeEndpointOS4((uid,pid)->uid==10100&&pid==42,()->{throw new AssertionError("legacy layout reader must not provide Hyos flags");});}
 static int receive(){return endpoint().receiveHyosFlags(new Parcel(DESCRIPTOR),0);}
 static HashMap<String,Object> prefs(Object...pairs){var m=new HashMap<String,Object>();for(int i=0;i<pairs.length;i+=2)m.put("prefs_key_"+pairs[i],pairs[i+1]);return m;}
 static void publish(Map<String,Object> m){ContentResolver.values=m;check(HomeLayoutNativeEndpointOS4.refreshFromProvider());}
 static void join(Thread t){try{t.join(5000);check(!t.isAlive());}catch(InterruptedException e){throw new AssertionError(e);}}
 static class Gate {final CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);void waitEntered(){try{check(entered.await(5,TimeUnit.SECONDS));}catch(InterruptedException e){throw new AssertionError(e);}}void block(){entered.countDown();try{check(release.await(5,TimeUnit.SECONDS));}catch(InterruptedException e){throw new AssertionError(e);}}}
 public static void main(String[] args){
 run("actual provider emits current schema with all typed keys in one getAll",()->{ContentResolver.values=prefs("allow_hook",true,"home_dock_add_blur","1");try(var c=ContentResolver.cursor()){check(c.moveToFirst());eq(c.getInt(0),HomeLayoutPrefsSnapshot.SCHEMA);eq(c.getColumnCount(),HomeLayoutPrefsSnapshot.specs().length+1);eq(ContentResolver.reads.get(),1);var keys=HomeLayoutPrefsSnapshot.specs();for(int i=0;i<keys.length;i++)eq(c.getColumnName(i+1),keys[i][1]);}});
 run("specs returned to caller cannot mutate authoritative schema",()->{var spec=HomeLayoutPrefsSnapshot.specs();var originalType=spec[0][0];spec[0][0]="wrong";eq(HomeLayoutPrefsSnapshot.specs()[0][0],originalType);publish(prefs("allow_hook",true));eq(receive(),1);});
 run("initial missing snapshot unavailable, not allowed defaults",()->eq(receive(),-1));
 run("empty actual provider snapshot is authoritative disabled",()->{publish(Map.of());eq(receive(),0);});
 run("shortcut preference is optional and old reply formats keep their original flags",()->{
  String key=HomeLayoutPrefsSnapshot.SHORTCUT_MENU_KEY;
  publish(prefs("allow_hook",true,"home_title_hide_report_text",true,key,true));
  var current=endpoint().receiveCombinedSnapshot(new Parcel(DESCRIPTOR),0);
  eq(current.flags(),97);
  eq(current.layout().policies(),5L);
  eq(receive(),33);
  for(boolean legacy:new boolean[]{true,false}){
   var reply=new Parcel("");
   HomeLayoutNativeEndpointOS4.writeCombinedReply(reply,current,true,!legacy);
   reply.setDataPosition(0);
   eq(reply.readInt(),legacy?0x48435332:0x48435333);
   eq(reply.readInt(),1);
   eq(reply.readInt(),legacy?33:97);
  }
  var policies=new Parcel("");
  HomeLayoutNativeEndpointOS4.writePolicies(policies,current.layout().policies());
  HomeLayoutNativeEndpointOS4.writeShortcutMenu(policies,current.layout().policies());
  policies.setDataPosition(8);
  eq(policies.readInt(),1);
  eq(policies.readInt(),0);
  eq(policies.readInt(),0x4843534d);
  eq(policies.readInt(),1);
  publish(prefs("allow_hook",true,"home_title_hide_report_text",true,key,"true"));
  eq(endpoint().receiveCombinedSnapshot(new Parcel(DESCRIPTOR),0).flags(),33);
 });
 run("share APK is carried only by the shortcut actions replies",()->{
  String key=HomeLayoutPrefsSnapshot.SHARE_APK_KEY;
  publish(prefs("allow_hook",true,key,true));
  var current=endpoint().receiveCombinedSnapshot(new Parcel(DESCRIPTOR),0);
  eq(current.flags(),129);
  eq(current.layout().policies(),8L);
  eq(receive(),1);
  for(boolean actions:new boolean[]{false,true}){
   var reply=new Parcel("");
   HomeLayoutNativeEndpointOS4.writeCombinedReply(reply,current,true,true,actions);
   reply.setDataPosition(0);
   eq(reply.readInt(),actions?0x48435334:0x48435333);
   eq(reply.readInt(),1);
   eq(reply.readInt(),actions?129:1);
  }
  var tail=new Parcel("");
  HomeLayoutNativeEndpointOS4.writeShortcutActions(tail,current.layout().policies());
  tail.setDataPosition(0);
  eq(tail.readInt(),0x48435341);
  eq(tail.readInt(),8);
  publish(prefs("allow_hook",true,key,false));
  eq(endpoint().receiveCombinedSnapshot(new Parcel(DESCRIPTOR),0).flags(),1);
 });
 run("freeform and share APK flags are independent",()->{
  String freeform=HomeLayoutPrefsSnapshot.FREEFORM_SHORTCUT_KEY;
  String share=HomeLayoutPrefsSnapshot.SHARE_APK_KEY;
  for (boolean shareEnabled : new boolean[]{false,true}) {
   publish(prefs("allow_hook",true,freeform,true,share,shareEnabled));
   var current=endpoint().receiveCombinedSnapshot(new Parcel(DESCRIPTOR),0);
   eq(current.flags(),257|(shareEnabled?128:0));
   eq(current.layout().policies(),16L|(shareEnabled?8L:0L));
  }
  publish(prefs("allow_hook",true,freeform,false,share,true));
  eq(endpoint().receiveCombinedSnapshot(new Parcel(DESCRIPTOR),0).flags(),129);
 });
 run("allow_hook absent fails closed",()->{publish(prefs("home_other_high_models",true));eq(receive(),0);});
 run("allow false fails closed despite all feature preferences",()->{publish(prefs("allow_hook",false,"home_other_high_models",true,"home_dock_bg_custom_enable",true));eq(receive(),0);});
 run("framework gate absent follows existing true default",()->{publish(prefs("allow_hook",true));eq(receive(),1);});
 run("framework false suppresses Hyos activation",()->{publish(prefs("allow_hook",true,"framework_api_allow_hook",false,"home_title_hide_report_text",true));eq(receive(),0);});

 run("framework same blocked fingerprint remains denied",()->{publish(prefs("allow_hook",true,"framework_api_allow_hook",false,"framework_check_reason","API_TOO_LOW","framework_check_name","FixtureFramework","framework_check_version","102-test","framework_check_version_code",102L));eq(receive(),0);});
 for(String part:new String[]{"name","version","version_code"})run("framework changed fingerprint permits same override as Java entry "+part,()->{var m=prefs("allow_hook",true,"framework_api_allow_hook",false,"framework_check_reason","SERVICE_ERROR","framework_check_name","FixtureFramework","framework_check_version","102-test","framework_check_version_code",102L,"home_title_hide_report_text",true);m.put("prefs_key_framework_check_"+part,part.equals("version_code")?101L:"previous");publish(m);eq(receive(),33);});
 run("framework whitespace normalization matches Java entry",()->{publish(prefs("allow_hook",true,"framework_api_allow_hook",false,"framework_check_reason","API_TOO_LOW","framework_check_name"," FixtureFramework ","framework_check_version"," 102-test ","framework_check_version_code",102L));eq(receive(),0);});
 run("missing reason cannot authorize changed framework",()->{publish(prefs("allow_hook",true,"framework_api_allow_hook",false,"framework_check_name","old"));eq(receive(),0);});
 run("empty reason cannot authorize changed framework",()->{publish(prefs("allow_hook",true,"framework_api_allow_hook",false,"framework_check_reason","","framework_check_name","old"));eq(receive(),0);});
 run("unavailable runtime cannot authorize override",()->{publish(prefs("allow_hook",true,"framework_api_allow_hook",false,"framework_check_reason","SERVICE_ERROR","framework_check_name","old"));BaseLoad.unavailable=true;eq(receive(),0);BaseLoad.unavailable=false;BaseLoad.fail=true;eq(receive(),0);});
 run("allowed stored gate does not require runtime fingerprint",()->{publish(prefs("allow_hook",true,"framework_api_allow_hook",true));BaseLoad.fail=true;eq(receive(),1);});
 run("global hook off overrides changed framework",()->{publish(prefs("allow_hook",false,"framework_api_allow_hook",false,"framework_check_reason","SERVICE_ERROR","framework_check_name","old"));eq(receive(),0);});
 run("64bit framework version code is not truncated",()->{long code=4294967398L;BaseLoad.versionCode=code;publish(prefs("allow_hook",true,"framework_api_allow_hook",false,"framework_check_reason","API_TOO_LOW","framework_check_name","FixtureFramework","framework_check_version","102-test","framework_check_version_code",code));eq(receive(),0);BaseLoad.versionCode=102L;eq(receive(),1);});
 for(Object[] wrong:new Object[][]{{"framework_check_reason",1},{"framework_check_name",1L},{"framework_check_version",false},{"framework_check_version_code",102},{"framework_check_version_code","102"}})run("wrong framework metadata type rejects whole revision "+Arrays.toString(wrong),()->{publish(prefs("allow_hook",true));ContentResolver.values=prefs("allow_hook",true,wrong[0],wrong[1]);check(!HomeLayoutNativeEndpointOS4.refreshFromProvider());eq(receive(),-1);});
 run("framework fields and gate share one physical revision",()->{Gate g=new Gate();ContentResolver.values=prefs("allow_hook",true,"framework_api_allow_hook",false,"framework_check_reason","SERVICE_ERROR","framework_check_name","old");ContentResolver.afterSnapshot=g::block;AtomicBoolean ok=new AtomicBoolean();Thread t=new Thread(()->ok.set(HomeLayoutNativeEndpointOS4.refreshFromProvider()));t.start();g.waitEntered();ContentResolver.values=prefs("allow_hook",true,"framework_api_allow_hook",false,"framework_check_reason","SERVICE_ERROR","framework_check_name","FixtureFramework","framework_check_version","102-test","framework_check_version_code",102L);g.release.countDown();join(t);check(ok.get());eq(receive(),1);ContentResolver.afterSnapshot=()->{};check(HomeLayoutNativeEndpointOS4.refreshFromProvider());eq(receive(),0);});
 String[] feature={"home_other_high_models","home_other_disable_prestart","home_dock_bg_custom_enable","home_title_hide_report_text"};int[] bits={2,4,16,32};
 for(int i=0;i<feature.length;i++){final int k=i;run("exact feature bit "+feature[i],()->{publish(prefs("allow_hook",true,feature[k],true));eq(receive(),1|bits[k]);});}
 run("soft glass requires active dock",()->{publish(prefs("allow_hook",true,"home_dock_add_blur","1"));eq(receive(),1);publish(prefs("allow_hook",true,"home_dock_bg_custom_enable",true,"home_dock_add_blur","1"));eq(receive(),25);});
 run("all supported features produce exactly63",()->{publish(prefs("allow_hook",true,"home_other_high_models",true,"home_other_disable_prestart",true,"home_dock_bg_custom_enable",true,"home_dock_add_blur","1","home_title_hide_report_text",true));eq(receive(),63);});
 run("unknown blur choice does not set soft glass",()->{publish(prefs("allow_hook",true,"home_dock_bg_custom_enable",true,"home_dock_add_blur","99"));eq(receive(),17);});
 run("fresh snapshot accepted and older than5 seconds rejected",()->{publish(prefs("allow_hook",true));try {
     android.os.SystemClock.source=()->System.nanoTime()+1_000_000_000L;eq(receive(),1);
     android.os.SystemClock.source=()->System.nanoTime()+6_000_000_000L;eq(receive(),-1);
 } finally {android.os.SystemClock.source=System::nanoTime;}});
 run("hot reload restored map never resurrects live authorization",()->{BaseHook.putHotReloadRuntimeState("OS4.HomeLayout.ProviderSnapshot.v1",Map.of("allow_hook",1,"home_title_hide_report_text",1));eq(receive(),-1);check(get("cachedValues")!=null);publish(prefs("allow_hook",true));eq(receive(),1);});
 run("fresh success then unavailable retires native authorization but preserves layout cache",()->{publish(prefs("allow_hook",true));Object cache=get("cachedValues");ContentResolver.failure="query";check(!HomeLayoutNativeEndpointOS4.refreshFromProvider());eq(receive(),-1);check(get("cachedValues")==cache);ContentResolver.failure="";publish(prefs("allow_hook",true,"home_title_hide_report_text",true));eq(receive(),33);});
 run("explicit settings clear resets enabled flags",()->{publish(prefs("allow_hook",true,"home_title_hide_report_text",true));eq(receive(),33);publish(Map.of());eq(receive(),0);});
 for(String mode:new String[]{"getAll","query","null","empty","columns","columnName","nullSchema","schema1","read","close"})run("malformed provider revokes fresh authorization "+mode,()->{publish(prefs("allow_hook",true));ContentResolver.failure=mode;check(!HomeLayoutNativeEndpointOS4.refreshFromProvider());eq(receive(),-1);});
 for(Object wrong:new Object[]{1,"true",1L})run("provider boolean wrong type refused "+wrong.getClass().getSimpleName(),()->{ContentResolver.values=prefs("allow_hook",wrong);check(!HomeLayoutNativeEndpointOS4.refreshFromProvider());eq(receive(),-1);});
 for(Object wrong:new Object[]{1,"invalid","2147483648"})run("provider string preference wrong representation refused "+wrong,()->{ContentResolver.values=prefs("allow_hook",true,"home_dock_add_blur",wrong);check(!HomeLayoutNativeEndpointOS4.refreshFromProvider());eq(receive(),-1);});
 run("wrong interface token throws before access",()->{publish(prefs("allow_hook",true));boolean threw=false;try{endpoint().receiveHyosFlags(new Parcel("wrong"),0);}catch(SecurityException expected){threw=true;}check(threw);});
 run("oneway and trailing payload refused",()->{publish(prefs("allow_hook",true));eq(endpoint().receiveHyosFlags(new Parcel(DESCRIPTOR),1),-1);eq(endpoint().receiveHyosFlags(new Parcel(DESCRIPTOR,99),0),-1);});
 for(int[] pair:new int[][]{{9999,42},{10100,0},{10100,-1},{10101,42},{10100,43}})run("caller gate refuses "+Arrays.toString(pair),()->{publish(prefs("allow_hook",true));Binder.setCallingIdentityForTest(pair[0],pair[1]);eq(receive(),-1);});
 run("UID must have exact Home package",()->{check(HomeLayoutNativeEndpointOS4.uidBelongsToLauncher(10100));PackageManager.packages=new String[]{"com.miui.home.fake"};check(!HomeLayoutNativeEndpointOS4.uidBelongsToLauncher(10100));PackageManager.packages=null;check(!HomeLayoutNativeEndpointOS4.uidBelongsToLauncher(10100));PackageManager.packages=new String[]{"com.other","com.miui.home"};check(HomeLayoutNativeEndpointOS4.uidBelongsToLauncher(10100));check(!HomeLayoutNativeEndpointOS4.uidBelongsToLauncher(1000));});
 run("package service failure cannot authorize caller",()->{PackageManager.fail=true;check(!HomeLayoutNativeEndpointOS4.uidBelongsToLauncher(10100));});
 run("default verifier rejects current host process despite spoofed UID mapping",()->{publish(prefs("allow_hook",true));Binder.setCallingIdentityForTest(10100,(int)ProcessHandle.current().pid());eq(new HomeLayoutNativeEndpointOS4().receiveHyosFlags(new Parcel(DESCRIPTOR),0),-1);});
 run("atomic real provider getAll revision survives concurrent settings change",()->{Gate g=new Gate();ContentResolver.values=prefs("allow_hook",true,"home_other_high_models",true);ContentResolver.afterSnapshot=g::block;AtomicBoolean ok=new AtomicBoolean();Thread t=new Thread(()->ok.set(HomeLayoutNativeEndpointOS4.refreshFromProvider()));t.start();g.waitEntered();ContentResolver.values=prefs("allow_hook",false,"home_title_hide_report_text",true);g.release.countDown();join(t);check(ok.get());eq(receive(),3);ContentResolver.afterSnapshot=()->{};check(HomeLayoutNativeEndpointOS4.refreshFromProvider());eq(receive(),0);});
 run("inflight refresh cannot publish after hot reload retirement",()->{Gate g=new Gate();ContentResolver.values=prefs("allow_hook",true);ContentResolver.afterSnapshot=g::block;set("refresher",null);AtomicBoolean ok=new AtomicBoolean(true);Thread t=new Thread(()->ok.set(HomeLayoutNativeEndpointOS4.refreshFromProvider()));t.start();g.waitEntered();check(HomeLayoutNativeEndpointOS4.pauseForHotReload());g.release.countDown();join(t);check(!ok.get());eq(receive(),-1);HomeLayoutNativeEndpointOS4.resumeAfterRejectedHotReload();set("refresher",new Thread());ContentResolver.afterSnapshot=()->{};check(HomeLayoutNativeEndpointOS4.refreshFromProvider());eq(receive(),1);});
 run("resume after retirement requires fresh provider authorization",()->{publish(prefs("allow_hook",true));check(HomeLayoutNativeEndpointOS4.pauseForHotReload());eq(receive(),-1);HomeLayoutNativeEndpointOS4.resumeAfterRejectedHotReload();set("refresher",new Thread());eq(receive(),-1);publish(prefs("allow_hook",true));eq(receive(),1);});
 System.out.println("RESULT passes="+passes+" failures="+failures+"; actual endpoint and snapshot builder, fixture Binder/ContentResolver/SharedPreferences; no Android Binder proof");if(failures>0)System.exit(1);
 }
}
