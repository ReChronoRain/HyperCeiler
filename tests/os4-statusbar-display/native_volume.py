# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the native OS4 dialog hooks and settings switches with local Java fixtures.

Pass optional dexdump extracts to verify the ROM's provider registration order.
"""
from pathlib import Path
from tempfile import TemporaryDirectory
import os, subprocess, sys
root=Path(__file__).resolve().parent
rules = root.parents[1] / "library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui"
settings = root.parents[1] / "library/core/src/main/java/com/sevtinge/hyperceiler/hooker/systemui/OtherSettings.java"
base='com.sevtinge.hyperceiler.libhook.'
ui='com.android.systemui.'
hook='io.github.lingqiqi5211.ezhooktool.xposed.'
stubs={
 hook+'common.HookParam':"""public class HookParam{
 public final Object[] args;public boolean skipped; public HookParam(Object...v){args=v;}
 public boolean isSkipped(){return skipped;}public Object[] getArgs(){return args;}public void setResult(Object r){assert r==null;skipped=true;}}""",
 hook+'java.IMethodHook':"""public interface IMethodHook{void before(io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam p);}""",
 base+'base.BaseHook':"""import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
 public abstract class BaseHook{
   public static IMethodHook cb;public static String omit;public static int registrations;
   public abstract void init();
   public void debugCallbackError(String name,Throwable t){throw new AssertionError(t);}
   public Class<?> findClassIfExists(String s){
     if(s.equals(omit))return null;
     try{return Class.forName(s);}catch(Exception e){throw new AssertionError(e);}}
   public void hookMethod(java.lang.reflect.Method m,IMethodHook hook){
     assert m.getName().equals("withPlugin");assert m.getParameterTypes()[0]==Class.class;registrations++;cb=hook;}}""",
 ui+'plugins.VolumeDialog':'public interface VolumeDialog{}',
 ui+'volume.dialog.VolumeDialogPlugin':'public final class VolumeDialogPlugin implements com.android.systemui.plugins.VolumeDialog{}',
 ui+'statusbar.policy.ExtensionControllerImpl':"""public class ExtensionControllerImpl{
  public static class ExtensionBuilder{
   public void withPlugin(Class<?> cls){}public void withDefault(java.util.function.Supplier<?> d){}
  }}""",
 'javax.inject.Provider':'public interface Provider<T>{ T get(); }',
 ui+'plugins.GlobalActions':'public interface GlobalActions{}',
 ui+'globalactions.GlobalActionsImpl':'public final class GlobalActionsImpl implements com.android.systemui.plugins.GlobalActions{}',
 ui+'globalactions.GlobalActionsComponent':"""import com.android.systemui.statusbar.policy.ExtensionControllerImpl;
 import com.android.systemui.plugins.*;
 import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
 import com.sevtinge.hyperceiler.libhook.base.BaseHook;
 public final class GlobalActionsComponent {
    public boolean expected;
    GlobalActions mPlugin;
    ExtensionControllerImpl mExtensionController;
    javax.inject.Provider<GlobalActions> mGlobalActionsProvider;
    public void start(){
       var args = new HookParam(GlobalActions.class);
       BaseHook.cb.before(args);
       assert args.skipped == expected;
       for (var other : new HookParam[]{new HookParam(), new HookParam((Object)null),
                new HookParam(VolumeDialog.class), new HookParam(GlobalActionsImpl.class),
                new HookParam(GlobalActions.class, String.class)}) {
           BaseHook.cb.before(other); assert !other.skipped;
       }
    }
    public void unrelated(){
       var args = new HookParam(GlobalActions.class);
       BaseHook.cb.before(args);
       assert !args.skipped;
    }
 }""",
 ui+'volume.VolumeDialogComponent':"""import com.android.systemui.statusbar.policy.*;
 import com.android.systemui.volume.dialog.*;
 import com.android.systemui.plugins.*;
 import io.github.lingqiqi5211.ezhooktool.xposed.common.*;
 import com.sevtinge.hyperceiler.libhook.base.*;
 import com.sevtinge.hyperceiler.libhook.rules.systemui.*;
 import com.android.systemui.globalactions.*;
 public final class VolumeDialogComponent{
  static boolean expected;
  public VolumeDialogComponent(int a,int b,int c,int d,int e,int f,ExtensionControllerImpl ext,int zz,VolumeDialogPlugin p){
    var held=new HookParam(VolumeDialog.class){
      public boolean isSkipped(){return true;}
    };
    BaseHook.cb.before(held);assert !held.skipped;
    for(Class<?> x:new Class<?>[]{String.class,VolumeDialogPlugin.class,VolumeDialog.class,GlobalActions.class,null}){
        var h=new HookParam(x);BaseHook.cb.before(h);assert h.skipped==(expected && x==VolumeDialog.class);
    }
  }
  static void check(boolean volume, boolean power, Class<?> omit, boolean volOk, boolean powerOk){
    BaseHook.omit = omit == null ? null : omit.getName();
    BaseHook.registrations = 0;
    BaseHook.cb = null;
    new NativeDialogsOS4(volume,power).init();
    assert BaseHook.registrations == (volOk || powerOk ? 1 : 0);
    if (!volOk && !powerOk) { assert BaseHook.cb == null; return; }
    expected = volOk;
    new VolumeDialogComponent(0,1,2,3,4,5,new ExtensionControllerImpl(),6,new VolumeDialogPlugin());
    var component = new GlobalActionsComponent();
    component.expected = powerOk;
    component.start();
    component.unrelated();
    var candidate=new HookParam(VolumeDialog.class);
    BaseHook.cb.before(candidate);assert !candidate.skipped;
  }
  public static void main(String[] args){
    for (boolean vol : new boolean[]{false,true})
      for (boolean power : new boolean[]{false,true}) check(vol,power,null,vol,power);
    check(true,true,ExtensionControllerImpl.ExtensionBuilder.class,false,false);
    for (var cl : new Class<?>[]{VolumeDialogComponent.class,VolumeDialog.class,VolumeDialogPlugin.class}) {
        check(true,false,cl,false,false);
        check(true,true,cl,false,true);
    }
    for (var cl : new Class<?>[]{GlobalActionsComponent.class,GlobalActions.class,GlobalActionsImpl.class}) {
        check(false,true,cl,false,false);
        check(true,true,cl,true,false);
    }
    System.out.println("PASS one registration, independent capabilities, exact owner, method and interface");
  }
 }"""
}
# Compile the same listener and migration methods used by the preference screen.
source = settings.read_text(encoding="utf-8")
bind = source[source.index("        boolean nativeDialogs ="):source.index("    }\n", source.index("        bindDialog(mPower"))]
migration = source[source.index("    private void bindDialog("):source.index("    private Preference.OnPreferenceChangeListener generateListener")]
stubs["android.os.Build"] = "public class Build { public static class VERSION { public static int SDK_INT = 37; } }"
stubs["fixture.SwitchTest"] = """
public final class SwitchTest {
    record ComponentName(String pkg, String name) {}
    static class Preference {
        interface OnPreferenceChangeListener { boolean onPreferenceChange(Preference p, Object value); }
        OnPreferenceChangeListener listener;
        boolean checked;
        boolean isChecked() { return checked; }
        void setOnPreferenceChangeListener(OnPreferenceChangeListener listener) { this.listener = listener; }
        boolean change(boolean v) { return listener == null || listener.onPreferenceChange(this, v); }
    }
    static class SwitchPreference extends Preference {}
    static class PackageManager {
        static final int COMPONENT_ENABLED_STATE_DISABLED = 2;
        int state;
        int queries;
        String expected;
        int getComponentEnabledSetting(ComponentName plugin) {
            queries++;
            assert plugin.name.equals(expected);
            if (state < 0) throw new SecurityException();
            return state;
        }
    }
    final SwitchPreference mVolume = new SwitchPreference(), mPower = new SwitchPreference();
    boolean fail;
    final PackageManager pm = new PackageManager();
    boolean os4 = true;
    int writes;
    boolean isHyperOSVersion(float v) { return os4 && v == 4f; }
    SwitchTest requireContext() { return this; }
    PackageManager getPackageManager() { return pm; }
    Preference.OnPreferenceChangeListener generateListener(ComponentName plugin) {
        return (p, v) -> { assert plugin.name.equals(pm.expected); writes++; if(fail)return false; pm.state = Boolean.TRUE.equals(v) ? 2 : 1; return true; };
    }
    void bind() {
""" + bind + "    }" + migration + """
    public static void main(String[] args) {
        for (boolean volume : new boolean[]{true,false}) {
            String name = volume ? "miui.systemui.volume.VolumeDialogPlugin"
                                 : "miui.systemui.globalactions.GlobalActionsPlugin";
            for (int state : new int[]{-1, 0, 1, 2, 3, 4}) {
                for (boolean enabled : new boolean[]{true, false}) {
                    var test = new SwitchTest();
                    test.pm.expected = name;
                    test.pm.state = state;
                    var toggle = volume ? test.mVolume : test.mPower;
                    toggle.checked = enabled;
                    test.bind();
                    assert test.pm.queries == 0 && test.writes == 0;
                    if (!enabled) assert toggle.change(true);
                    boolean legacy = enabled && state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
                    assert toggle.change(false);
                    assert test.pm.state == (legacy ? 1 : state);
                    for (int i=0; i<10; i++) assert toggle.change(true) && toggle.change(false);
                    assert test.writes == (legacy ? 1 : 0);
                    assert test.pm.queries == (enabled ? 1 : 0);
                }
            }
            var old = new SwitchTest();
            old.os4 = false;
            old.pm.expected = name;
            old.bind();
            var toggle = volume ? old.mVolume : old.mPower;
            assert toggle.change(true) && old.pm.state == 2;
            assert toggle.change(false) && old.pm.state == 1;
        }
        var retry = new SwitchTest();
        retry.mPower.checked = true;
        retry.pm.expected = "miui.systemui.globalactions.GlobalActionsPlugin";
        retry.pm.state = 2;
        retry.bind();
        retry.fail = true;
        assert !retry.mPower.change(false) && retry.pm.state == 2;
        retry.fail = false;
        assert retry.mPower.change(false) && retry.pm.state == 1 && retry.writes == 2;
        assert retry.mPower.change(false) && retry.pm.queries == 2;
        System.out.println("PASS 24 switch states, failed migration retry and one-time legacy query");
    }
}"""
with TemporaryDirectory() as work:
    tmp=Path(work)
    env=dict(os.environ,TMPDIR=work,JAVA_TOOL_OPTIONS=f"-Djava.io.tmpdir={work} -Duser.home={work} -XX:-UsePerfData")
    for name,impl in stubs.items():
        pkg,cl=name.rsplit('.',1)
        (tmp/(cl+'.java')).write_text('package '+pkg+';\n'+impl)
    subprocess.run(['javac','--release','17','-d',tmp,rules/'NativeDialogsOS4.java',*tmp.glob('*.java')],env=env,check=True)
    subprocess.run(['java','-ea','-cp',tmp,ui+'volume.VolumeDialogComponent'],env=env,check=True)
    subprocess.run(['java','-ea','-cp',tmp,'fixture.SwitchTest'],env=env,check=True)
for n in sys.argv[1:]:
    s=Path(n).read_text(encoding='utf-8')
    if 'GlobalActionsComponent.start:()V' in s and ';.mGlobalActionsProvider:' in s:
        start=s.split('GlobalActionsComponent.start:()V',1)[1].split('|[')[0]
        assert start.count(';.withPlugin:')==1
        required=[';.mExtensionController:Lcom/android/systemui/statusbar/policy/ExtensionControllerImpl;',
                  'Lcom/android/systemui/plugins/GlobalActions;', ';.withPlugin:(Ljava/lang/Class;)V',
                  ';.mGlobalActionsProvider:Ljavax/inject/Provider;', ';.withDefault:(Ljava/util/function/Supplier;)V',
                  ';.build:()', ';.mPlugin:Lcom/android/systemui/plugins/GlobalActions;']
        positions=[start.index(k) for k in required]
        assert positions==sorted(positions)
        print('PASS',n,'global actions plugin and native provider order')
        continue
    focus=s[s.index('VolumeDialogComponent.<init>'):]
    assert 'Lcom/android/systemui/volume/dialog/VolumeDialogPlugin;)V' in focus
    assert focus.index('Lcom/android/systemui/plugins/VolumeDialog;')<focus.index('withPlugin:(Ljava/lang/Class;)V')<focus.index('withDefault:(Ljava/util/function/Supplier;)V')<focus.index('ExtensionBuilder;.build:')
    assert 'VolumeDialog;.destroy:()V' in s and 'VolumeDialog;.init:' in s
    print('PASS',n,'volume plugin and native provider order')
