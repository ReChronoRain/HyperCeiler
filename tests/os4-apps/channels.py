#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the real channel-settings hook on a JVM, without a device or user data."""
from pathlib import Path
import subprocess
import tempfile

HOOK = 'com.sevtinge.hyperceiler.libhook'
API = 'io.github.lingqiqi5211.ezhooktool.xposed'
SETTINGS = 'com.android.settings.notification'
REPO = Path(__file__).resolve().parents[2]
SOURCE = REPO / 'library/libhook/src/main/java' / HOOK.replace('.', '/') / 'rules/systemsettings/MoreNotificationSettings.java'


def test(root):
    def source(path, body):
        package, name = path.rsplit('.', 1)
        target = root / package.replace('.', '/') / (name + '.java')
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text('package ' + package + ';\n' + body, encoding='utf8')

    source('android.os.Bundle', """
public class Bundle { public void putString(String key,String value){} public void putInt(String key,int value){} }
""")
    source('android.os.Process', 'public class Process {public static Object myUserHandle(){return null;}}')
    source('android.content.Context', 'public class Context {public ClassLoader getClassLoader(){return null;}}')
    source('android.content.Intent', """
public class Intent {
    public static final int FLAG_ACTIVITY_CLEAR_TASK=1, FLAG_ACTIVITY_NEW_TASK=2;
    public Intent(String s){} public void addFlags(int flags){} public void putExtra(String k,Object v){}
    public void setClassName(String pkg,String cls){}
}
""")
    source('android.app.NotificationChannel', """
public class NotificationChannel {
    public int importance=3,locks;
    public boolean badge=true;
    public String getId(){return "test.channel";}
    public int getImportance(){return importance;}
    public void setImportance(int n){importance=n;}
    public boolean canShowBadge(){return badge;}
    public void setShowBadge(boolean b){badge=b;}
    public void lockFields(int mask){locks|=mask;}
}
""")
    source('androidx.preference.Preference', """
public class Preference {
    public interface OnPreferenceChangeListener { boolean onPreferenceChange(Preference p,Object value); }
    public final String key;
    public boolean checked;
    public int index=-1;
    private OnPreferenceChangeListener listener;
    public Preference(String k){key=k;}
    public String getKey(){return key;}
    public static class PublicSpinner extends Preference {
        public PublicSpinner(){super("importance");}
        public int findIndexOfValue(String value){return java.util.List.of("4","3","2","1").indexOf(value);}
    }
    public static class OldSpinner extends Preference {
        public OldSpinner(){super("importance");}
        public int findSpinnerIndexOfValue(String value){return java.util.List.of("1","2","3","4").indexOf(value);}
    }
    public static class Both extends OldSpinner {
        public int findIndexOfValue(String value){return java.util.List.of("4","3","2","1").indexOf(value);}
    }
    public void setValueIndex(int value){index=value;}
    public void setChecked(boolean b){checked=b;}
    public OnPreferenceChangeListener getOnPreferenceChangeListener(){return listener;}
    public void setOnPreferenceChangeListener(OnPreferenceChangeListener l){listener=l;}
    public boolean change(Object value){return listener.onPreferenceChange(this,value);}
}
""")
    source('com.sevtinge.hyperceiler.common.log.XposedLog', """
public class XposedLog { public static void w(Object... x){} public static void e(Object... x){} }
""")
    source(API + '.common.HookParam', """
public class HookParam {
    final Object owner; final Object[] args;
    public HookParam(Object o,Object... a){owner=o;args=a;}
    public Object getThisObject(){return owner;} public Object[] getArgs(){return args;}
    public void setResult(Object v){}
}
""")
    source(API + '.java.IMethodHook', """
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public interface IMethodHook {default void before(HookParam p){} default void after(HookParam p){}}
""")
    source(HOOK + '.base.BaseHook', """
import java.util.*;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
public abstract class BaseHook {
    protected static final String TAG="channels";
    public abstract void init();
    public static final Map<String,IMethodHook> hooks=new HashMap<>();
    public static String missing="";
    public static String getPackageName(){return "com.android.settings";}
    public static ClassLoader getClassLoader(){return BaseHook.class.getClassLoader();}
    public static Class<?> findClassIfExists(String n,ClassLoader loader){
        if(n.equals(missing))return null;
        try{return Class.forName(n,false,loader);}catch(ClassNotFoundException e){return null;}
    }
    public static Class<?> findClass(String n,ClassLoader loader){return Objects.requireNonNull(findClassIfExists(n,loader));}
    public static void hookAllMethods(Class<?> c,String method,IMethodHook hook){
        if(hooks.putIfAbsent(c.getName()+"."+method,hook)!=null)throw new AssertionError("duplicate "+c);
    }
    public static void hookAllMethods(String c,String m,IMethodHook h){hookAllMethods(findClass(c,getClassLoader()),m,h);}
    public static Object getObjectField(Object o,String n){
        try{return o.getClass().getField(n).get(o);}catch(Exception e){throw new AssertionError(e);}
    }
    public static void setObjectField(Object o,String n,Object v){
        try{o.getClass().getField(n).set(o,v);}catch(Exception e){throw new AssertionError(e);}
    }
    public static Object callMethod(Object o,String name,Object... args){
        for(var method:o.getClass().getMethods())if(method.getName().equals(name)&&method.getParameterCount()==args.length)
            try{return method.invoke(o,args);}catch(Exception e){throw new AssertionError(e);}
        throw new AssertionError(name);
    }
    public static Object callStaticMethod(Class<?> c,String n,Object... a){
        for(var method:c.getMethods())if(method.getName().equals(n)&&method.getParameterCount()==a.length)
            try{return method.invoke(null,a);}catch(Exception e){throw new AssertionError(e);}
        throw new AssertionError(n);
    }
}
""")
    source(SETTINGS + '.NotificationSettingsHelper', """
import android.content.Context;
public class NotificationSettingsHelper {
    public static final Context context=new Context();
    public static boolean appAllowed=true,channelAllowed=true,ignoreWrite;
    public static int writes;
    public static void setShowKeyguard(Context ctx,String pkg,String id,boolean show){
        assert ctx==context && "target.app".equals(pkg) && "test.channel".equals(id);
        writes++;
        if(!ignoreWrite)channelAllowed=show;
    }
    public static boolean canShowKeyguard(Context ctx,String pkg,String id){
        assert ctx==context && "target.app".equals(pkg);
        assert id==null || "test.channel".equals(id);
        return id==null?appAllowed:channelAllowed;
    }
}
""")
    source(SETTINGS + '.BaseNotificationSettings', """
import androidx.preference.Preference;
import android.app.NotificationChannel;
public class BaseNotificationSettings {
    public Preference importance=new Preference.PublicSpinner(),badge=new Preference("setting_badge"),mImportance,mBadge;
    public Preference keyguard=new Preference("allow_keyguard"),mAllowKeyguard;
    public String mTargetPkg="target.app";
    public android.content.Context getContext(){return NotificationSettingsHelper.context;}
    public boolean canShowKeyguard(){return canShowKeyguard(null);}
    public boolean canShowKeyguard(String id){
        return NotificationSettingsHelper.canShowKeyguard(getContext(),mTargetPkg,id);
    }
    public NotificationChannel mChannel=new NotificationChannel();
    public int mBackupImportance=3,mUid=12345,updates,dependents,refreshes;
    public boolean blocked,configurable=true;
    public String mPkg="test.app";
    public BaseNotificationSettings mBackend=this;
    public Preference findPreference(String key){
        if(keyguard!=null&&keyguard.key.equals(key))return keyguard;
        if(importance!=null&&importance.key.equals(key))return importance;
        return badge!=null&&badge.key.equals(key)?badge:null;
    }
    public boolean isChannelConfigurable(NotificationChannel c){return configurable;}
    public boolean isChannelBlocked(NotificationChannel c){return blocked;}
    public void setChecked(Preference p,boolean b){p.setChecked(b);}
    public void updateChannel(String pkg,int uid,NotificationChannel channel){
        assert mPkg.equals(pkg)&&uid==mUid&&channel==mChannel;updates++;
    }
    public void updateDependents(boolean blocked){assert !blocked;dependents++;}
    public void refreshNotificationShade(boolean blocked){assert !blocked;refreshes++;}
}
""")
    for path in (SETTINGS, SETTINGS + '.app'):
        source(path + '.ChannelNotificationSettings', """
public class ChannelNotificationSettings extends com.android.settings.notification.BaseNotificationSettings {
    private void setupChannelDefaultPrefs(){}
}
""")
    source(SETTINGS + '.ChannelTest', """
import androidx.preference.Preference;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.rules.systemsettings.MoreNotificationSettings;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.hooks;
public class ChannelTest {
    static final String A="com.android.settings.notification.ChannelNotificationSettings",
                        B="com.android.settings.notification.app.ChannelNotificationSettings";
    static void setup(BaseNotificationSettings s){
        hooks.get(s.getClass().getName()+".setupChannelDefaultPrefs").after(new HookParam(s));
    }
    static void changes(BaseNotificationSettings s){
        setup(s);
        assert s.mImportance==s.importance && s.importance.index==1;
        assert s.mBadge==s.badge;
        assert s.updates==0 && s.mChannel.locks==0;
        assert s.importance.change("2");
        assert s.mBackupImportance==2 && s.mChannel.importance==2 && s.mChannel.badge;
        assert s.mChannel.locks==4 && s.updates==1 && s.dependents==1;
        assert s.badge.change(false);
        assert !s.mChannel.badge && s.mChannel.importance==2;
        assert s.mChannel.locks==(4|128) && s.updates==2 && s.refreshes==1;
    }
    static void keyguard(){
        var s=new com.android.settings.notification.app.ChannelNotificationSettings();
        setup(s);
        assert s.mAllowKeyguard==s.keyguard && NotificationSettingsHelper.writes==0;
        NotificationSettingsHelper.appAllowed=false;
        assert !s.keyguard.change(false) && !s.keyguard.change(true);
        NotificationSettingsHelper.appAllowed=true;
        assert !s.keyguard.change("false") && !s.keyguard.change(null);
        s.configurable=false;assert !s.keyguard.change(false);
        s.configurable=true;s.blocked=true;assert !s.keyguard.change(false);s.blocked=false;
        assert NotificationSettingsHelper.writes==0 && NotificationSettingsHelper.channelAllowed;
        assert s.keyguard.change(false) && !NotificationSettingsHelper.channelAllowed;
        assert s.keyguard.change(true) && NotificationSettingsHelper.channelAllowed;
        NotificationSettingsHelper.ignoreWrite=true;
        assert !s.keyguard.change(false) && NotificationSettingsHelper.channelAllowed;
        assert NotificationSettingsHelper.writes==3 && s.updates==0 && s.mChannel.locks==0;
    }
    public static void main(String[] args){
        for(String missing:new String[]{A,B,""}){
            hooks.clear();BaseHook.missing=missing;new MoreNotificationSettings().init();
            for(String owner:new String[]{A,B})
                assert hooks.containsKey(owner+".setupChannelDefaultPrefs")!=owner.equals(missing):owner;
            if(!missing.equals(A))changes(new ChannelNotificationSettings());
            if(!missing.equals(B))changes(new com.android.settings.notification.app.ChannelNotificationSettings());
        }
        keyguard();
        var old=new ChannelNotificationSettings();old.importance=new Preference.OldSpinner();setup(old);
        assert old.importance.index==2 && old.importance.change("2") && old.updates==1;
        var both=new ChannelNotificationSettings();both.importance=new Preference.Both();setup(both);
        assert both.importance.index==1;
        var system=new ChannelNotificationSettings();
        Preference.OnPreferenceChangeListener veto=(p,value)->false;
        system.importance.setOnPreferenceChangeListener(veto);system.badge.setOnPreferenceChangeListener(veto);
        system.keyguard.setOnPreferenceChangeListener(veto);
        setup(system);assert system.keyguard.getOnPreferenceChangeListener()==veto;
        assert system.importance.getOnPreferenceChangeListener()==veto && system.badge.getOnPreferenceChangeListener()==veto;
        assert !system.importance.change("2") && !system.badge.change(false) && system.updates==0;
        var legacy=new ChannelNotificationSettings();
        legacy.importance=null;legacy.badge=new Preference("badge");setup(legacy);
        assert legacy.mBadge==legacy.badge && legacy.badge.change(false);
        assert legacy.updates==1 && !legacy.mChannel.badge && legacy.mChannel.locks==128;
        var bad=new ChannelNotificationSettings();setup(bad);
        var listener=bad.importance.getOnPreferenceChangeListener();
        setup(bad);assert listener==bad.importance.getOnPreferenceChangeListener();
        for(Object v:new Object[]{null,2,"0","-1","6","22",""})assert !bad.importance.change(v);
        assert !bad.badge.change(null);
        bad.blocked=true;
        assert !bad.importance.change("2") && !bad.badge.change(false);
        bad.blocked=false;bad.configurable=false;
        assert !bad.importance.change("2") && !bad.badge.change(false);
        bad.configurable=true;bad.mChannel.importance=0;
        assert !bad.importance.change("2") && !bad.badge.change(false);
        bad.mChannel.importance=3;bad.mBackend=null;
        assert !bad.importance.change("2") && !bad.badge.change(false);
        bad.mBackend=bad;
        assert !bad.importance.change("bad") && !bad.badge.change("false");
        assert bad.updates==0 && bad.mBackupImportance==3 && bad.mChannel.importance==3 && bad.mChannel.badge;
        assert bad.mChannel.locks==0 && bad.dependents==0 && bad.refreshes==0;
        for(String key:new String[]{"importance","setting_badge","badge","allow_keyguard","ringtone"}){
            HookParam p=new HookParam(bad,new Preference(key),false);
            hooks.get(BaseNotificationSettings.class.getName()+".setPrefVisible").before(p);
            assert p.getArgs()[1].equals(!key.equals("ringtone"));
        }
    }
}
""")
    subprocess.run(['javac', '-encoding', 'UTF-8', '--release', '17', '-d', root, SOURCE,
                    *root.rglob('*.java')], check=True)
    subprocess.run(['java', '-ea', '-cp', root, SETTINGS + '.ChannelTest'], check=True)


if __name__ == '__main__':
    with tempfile.TemporaryDirectory() as work:
        test(Path(work))
    print('PASS both channel screens, absent variants, system listeners, spinner variants, badge, keyguard and invalid events')
