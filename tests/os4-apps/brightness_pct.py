#!/usr/bin/env python3
"""用两种开始事件验证生产亮度回调。依赖 JDK 17 或更高版本、Kotlin 2.4 编译器。"""
from pathlib import Path
import tempfile,shutil,subprocess,os

ROOT=Path(__file__).resolve().parents[2]
def kotlin_home():
    if os.environ.get('KOTLIN_HOME'):
        return Path(os.environ['KOTLIN_HOME'])
    kotlinc=shutil.which('kotlinc')
    if not kotlinc:
        raise SystemExit('请将 Kotlin 编译器的安装目录配置到 KOTLIN_HOME')
    return Path(kotlinc).resolve().parents[1]

JAVA={
'android.annotation.SuppressLint': 'public @interface SuppressLint {String[] value();}',
'android.content.Context':'public class Context {}',
'android.view.View':'''public class View {
 Object tag; ViewGroup parent;int vis;
 public View(android.content.Context c){} public static final int VISIBLE=0,GONE=8;
 public void setTag(Object t){tag=t;}public Object getTag(){return tag;}
 public void setVisibility(int v){vis=v;}public int getVisibility(){return vis;}
 public ViewGroup getParent(){return parent;}
 public boolean isAttachedToWindow(){return parent!=null&&parent.isAttachedToWindow();}
 public boolean isShown(){return vis==VISIBLE&&(parent==null||parent.isShown());}
}''',
'android.view.ViewGroup':'''public class ViewGroup extends View {
 public boolean attached;public ViewGroup(android.content.Context c){super(c);}
 public boolean isAttachedToWindow(){return attached||super.isAttachedToWindow();}
 public void addView(View v){if(v.parent!=null)throw new AssertionError();v.parent=this;}
 public void removeView(View v){if(v.parent!=this)throw new AssertionError();v.parent=null;}
 public android.content.Context getContext(){return null;}
}''',
'android.widget.FrameLayout':'''public class FrameLayout extends android.view.ViewGroup {
 public FrameLayout(android.content.Context c){super(c);}
}''',
'android.widget.SeekBar':'''public class SeekBar extends android.view.View {
 int level,max;
 public SeekBar(android.content.Context c){super(c);}
 public int getMax(){return max;} public void setMax(int i){max=i;}
 public int getProgress(){return level;} public void setProgress(int i){level=i;}
}''',
'android.widget.TextView':'''public class TextView extends android.view.View {
 CharSequence text;public TextView(android.content.Context c){super(c);}
 public CharSequence getText(){return text;} public void setText(CharSequence s){text=s;}
}''',
'miui.systemui.controlcenter.windowview.ControlCenterWindowViewImpl':'''public final class ControlCenterWindowViewImpl extends android.widget.FrameLayout {
 public ControlCenterWindowViewImpl(android.content.Context c){super(c);}
}''',
'com.sevtinge.hyperceiler.common.log.XposedLog':'public class XposedLog {public static void e(String a,String b){}}',
'com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool':'''
import android.view.*;import android.widget.*;
public class AppsTool{
 public static TextView mPct;
 public static int creates,calls;
 public static void initPct(ViewGroup host,int tag){calls++;
    if(mPct==null){creates++;mPct=new TextView(host.getContext());host.addView(mPct);}
    mPct.setTag(tag);mPct.setVisibility(View.GONE);
 }
 public static void removePct(TextView v){
    if(v!=null){v.setVisibility(View.GONE);((ViewGroup)v.getParent()).removeView(v);mPct=null;}
 }
}''',
'io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam':'''
public class HookParam {
 private final Object listener;private final Object[] args;
 public HookParam(Object o,Object... a){listener=o;args=a;}
 public Object getThisObject(){return listener;} public Object[] getArgs(){return args;}
}''',
'io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook':'''
public interface IMethodHook {void after(io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam param);}
''',
'com.sevtinge.hyperceiler.libhook.base.BaseHook':'''
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
public abstract class BaseHook {
 public abstract void init();
 public static int max=1000;
 public static java.util.Map<String,IMethodHook> hooks=new java.util.HashMap<>();
 protected void hookAllMethods(String c,String name,IMethodHook h){hooks.put(name,h);}
 protected Class<?> findClassIfExists(String c){return BaseHook.class;}
 protected Object getStaticObjectField(Class<?> c,String f){return max;}
}'''}
KT={
'Api.kt':'''package com.sevtinge.hyperceiler.libhook.utils.api
object DeviceHelper{object System{
 var version=4f
 fun isMoreHyperOSVersion(x:Float)=version>=x
}}
''',
'Core.kt':'''package io.github.lingqiqi5211.ezhooktool.core
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper
object Old { @JvmField var host:Any?=null; @JvmField var lookups=0; @JvmField var access=0 }
class LocalHookTarget(val n:String) {fun name(key:String){check(key=="onStartTrackingTouch")}}
fun loadClass(key:String,cl:ClassLoader):LocalHookTarget{
 if (key.endsWith(".PluginComponentFactory")){Old.lookups++;if(DeviceHelper.System.version>=4f)throw ClassNotFoundException()}
 return LocalHookTarget(key)
}
fun LocalHookTarget.findMethod(f:LocalHookTarget.()->Unit):LocalHookTarget{f();return this}
fun LocalHookTarget.callStaticMethod(name:String):Any?{check(name=="getInstance");Old.access++;return Old}
fun Any.callMethod(name:String):Any?=if(this===Old){Old.access++;Old} else javaClass.getMethod(name).invoke(this)
''',
'Hooks.kt':'''package io.github.lingqiqi5211.ezhooktool.xposed.dsl
import io.github.lingqiqi5211.ezhooktool.core.*
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
object Registry{
 val callbacks=linkedMapOf<String,(HookParam)->Unit>()
 @JvmStatic fun fire(index:Int,p:HookParam){callbacks.values.elementAt(index)(p)}
}
fun LocalHookTarget.createBeforeHook(cb:(HookParam)->Unit){Registry.callbacks[n]=cb}
fun Any.getObjectField(key:String):Any?=if(this===Old){Old.access++;if(key=="windowView")Old.host else Old} else javaClass.getField(key).get(this)
'''}
COMMON='''import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.NewBrightnessPct;
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.BrightnessPct;
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import miui.systemui.controlcenter.windowview.ControlCenterWindowViewImpl;
import io.github.lingqiqi5211.ezhooktool.core.Old;
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.Registry;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import android.widget.*;
import android.view.View;
import static com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool.*;
public class Cases{
 public static int attempts,starts,factories,chain,created;
 public static class Holder{public SeekBar bar;public SeekBar getVSlider(){return bar;}}
 public static class Event{public Holder this$0=new Holder();}
 static void check(boolean x){if(!x)throw new AssertionError();}
 static void change(int n){BaseHook.hooks.get("onChanged").after(new HookParam(null,null,true,false,n,false));}
 static void stop(){BaseHook.hooks.get("onStop").after(new HookParam(null,42));}
 public static void run(SeekBar bar,ControlCenterWindowViewImpl root){
    var listener=new Event();listener.this$0.bar=bar;
    new BrightnessPct().init();NewBrightnessPct.INSTANCE.initLoaderHook(Cases.class.getClassLoader());
    bar.setMax(1000);bar.setProgress(375);
    var noarg=new HookParam(listener);var direct=new HookParam(listener,bar);
    Registry.fire(0,new HookParam(new Object()));check(mPct==null);
    bar.setVisibility(View.GONE);Registry.fire(1,direct);check(mPct==null);bar.setVisibility(View.VISIBLE);
    Registry.fire(0,noarg);attempts++;check(mPct!=null&&mPct.getParent()==root&&"37%".contentEquals(mPct.getText()));
    check(mPct.getVisibility()==View.VISIBLE&&(int)mPct.getTag()==2);
    var first=mPct;change(455);Registry.fire(1,direct);check(mPct==first&&calls==1&&"45%".contentEquals(mPct.getText()));
    attempts++;starts=calls;created=creates;chain=Old.access;factories=Old.lookups;
    check(factories==0&&chain==0&&starts==1&&created==1&&attempts==2);
    change(-1);change(1001);BaseHook.max=0;change(0);BaseHook.max=1000;
    BaseHook.hooks.get("onChanged").after(new HookParam(null,0));
    check("45%".contentEquals(mPct.getText()));
    change(0);check("0%".contentEquals(mPct.getText()));
    change(1000);check("100%".contentEquals(mPct.getText()));
    stop();stop();check(mPct==null&&first.getParent()==null);
    Registry.fire(1,direct);check(mPct!=null&&"37%".contentEquals(mPct.getText()));stop();
    initPct(root,3);var volume=mPct;mPct.setText("音量");
    Registry.fire(0,noarg);Registry.fire(1,direct);change(900);stop();
    check(mPct==volume&&(int)mPct.getTag()==3&&"音量".contentEquals(mPct.getText()));removePct(mPct);
    check(bar.getProgress()==375&&bar.getMax()==1000);
    DeviceHelper.System.INSTANCE.setVersion(3f);Old.host=root;
    Registry.fire(0,noarg);check(mPct!=null&&mPct.getParent()==root);stop();check(mPct==null);
    DeviceHelper.System.INSTANCE.setVersion(4f);
 }
'''
JVM=COMMON+''' public static void main(String[] args){
    var root=new ControlCenterWindowViewImpl(null);root.attached=true;
    var layer=new FrameLayout(null);var bar=new SeekBar(null);root.addView(layer);layer.addView(bar);
    run(bar,root);
       var cb=new HookParam(new Event(),bar);
       bar.setMax(0);Registry.fire(1,cb);check(mPct==null);bar.setMax(1000);
       root.attached=false;Registry.fire(1,cb);check(mPct==null);
       var wrong=new FrameLayout(null);wrong.attached=true;var b=new SeekBar(null);b.setMax(100);wrong.addView(b);
       Registry.fire(1,new HookParam(new Event(),b));check(mPct==null);
       initPct(root,2);root.removeView(mPct);stop();check(mPct==null);
       initPct(root,2);var second=new ControlCenterWindowViewImpl(null);second.attached=true;second.addView(b=new SeekBar(null));b.setMax(100);
       Registry.fire(1,new HookParam(new Event(),b));check(mPct.getParent()==second);stop();
    System.out.println("双回调，工厂查询 "+factories+"，工厂链访问 "+chain+"，初始化 "+starts+"，创建 "+created);
    System.out.println("新版通过双入口、去重、初始化、更新边界、混合提示、重建、错误宿主、脱离与旧版工厂回归");
 }
}
'''
def verify(tmp):
    src=tmp/'src';src.mkdir()
    classes=tmp/'classes';classes.mkdir()
    KOT=kotlin_home()
    def run(*args):subprocess.run(args,cwd=tmp,check=True)
    java=[]
    for key,body in JAVA.items():
        pkg,_,name=key.rpartition('.');f=src/(name+'.java');java.append(f)
        f.write_text('package '+pkg+';\n'+body,'utf8')
    for name,body in KT.items():(src/name).write_text(body,'utf8')
    lib=KOT/'lib/kotlin-stdlib.jar'
    cp=os.pathsep.join([str(classes),str(lib)])
    for path in ['plugin/systemui/NewBrightnessPct.kt','other/BrightnessPct.java']:
        name=Path(path).name
        direct=ROOT/'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui'/path
        shutil.copyfile(direct,src/name)
    run('javac','--release','17','-encoding','UTF-8','-classpath',cp,'-d',classes,*java,src/'BrightnessPct.java')
    run('java','-cp',KOT/'lib/kotlin-compiler.jar','org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-kotlin-home',KOT,'-jvm-target','17','-no-reflect','-classpath',cp,'-d',classes,*src.glob('*.kt'))
    (src/'Cases.java').write_text(JVM,encoding='utf8')
    run('javac','--release','17','-encoding','UTF-8','-cp',cp,'-d',classes,src/'Cases.java')
    run('java','-cp',cp,'Cases')

if __name__=='__main__':
    with tempfile.TemporaryDirectory() as folder:
        verify(Path(folder))
