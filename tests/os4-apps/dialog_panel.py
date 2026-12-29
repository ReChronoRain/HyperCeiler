#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Exercise the production dialog hook and drawables against a small Android view fixture."""
import subprocess
import tempfile
from pathlib import Path

from dialog_blur import STUBS, JAVA, BASE

STUBS = dict(STUBS)
del STUBS[BASE+'rules.various.dialog.DialogPanelBackground'], STUBS[BASE+'utils.hookapi.blur.BlurUtils']
STUBS.update({
    'android.content.Context': 'public class Context {}',
    'androidx.annotation.NonNull': 'public @interface NonNull {}',
    'android.text.TextUtils': 'public class TextUtils {public static boolean isEmpty(String s){return s==null||s.isEmpty();}}',
    'android.os.Looper': """
public class Looper {
    static final Looper main=new Looper();
    public static boolean worker;
    public static Looper myLooper(){return worker?null:main;}
    public static Looper getMainLooper(){return main;}
}""",
    'android.os.Handler': """
public class Handler {
    public Handler(Looper ignored){}
    public static Runnable task;
    public boolean post(Runnable r){task=r;return true;}
}""",
    'android.graphics.Color': """
public class Color {
    public static int argb(int a,int r,int g,int b){return (a<<24)|(r<<16)|(g<<8)|b;}
}""",
    'android.graphics.drawable.Drawable': 'public class Drawable {public int color,corner,radius;}',
    'android.graphics.drawable.GradientDrawable': """
public class GradientDrawable extends Drawable {
    public static final int RECTANGLE=0;
    public void setColor(int value){color=value;}
    public void setCornerRadius(float value){corner=(int)value;}
    public void setShape(int ignored){}
}""",
    'android.view.View': """
import android.graphics.drawable.Drawable;
import java.util.ArrayList;
public class View {
    public interface OnAttachStateChangeListener {
        void onViewAttachedToWindow(View v);
        void onViewDetachedFromWindow(View v);
    }
    public final ArrayList<OnAttachStateChangeListener> observers=new ArrayList<>();
    public final android.widget.FrameLayout.LayoutParams params=new android.widget.FrameLayout.LayoutParams();
    public Drawable background=new Drawable();
    public int updates,layouts;
    private boolean attached;
    public android.content.Context getContext(){return new android.content.Context();}
    public Object getLayoutParams(){return params;}
    public void setLayoutParams(Object p){assert p==params;layouts++;}
    public Drawable getBackground(){return background;}
    public void setBackground(Drawable d){background=d;updates++;}
    public boolean isAttachedToWindow(){return attached;}
    public void addOnAttachStateChangeListener(OnAttachStateChangeListener l){observers.add(l);}
    public void removeOnAttachStateChangeListener(OnAttachStateChangeListener l){observers.remove(l);}
    public void attach(){attached=true;for(var l:observers)l.onViewAttachedToWindow(this);}
    public void detach(){attached=false;for(var l:observers)l.onViewDetachedFromWindow(this);}
}""",
    'com.sevtinge.hyperceiler.common.log.AndroidLog': 'public class AndroidLog {public static void e(Object... args){}}',
    BASE+'utils.api.DisplayUtils': """
public class DisplayUtils {
    public static int dp2px(int x){return x*3;}
    public static int dp2px(android.content.Context c,int x){return x*3;}
}""",
    'com.sevtinge.hyperceiler.common.utils.PrefsBridge': """
public class PrefsBridge {
    public static boolean blur,custom,frost;
    public static int gravity,radius,tint,corner,amount;
    public static int getStringAsInt(String k,int d){return k.equals("various_dialog_gravity")?gravity:d;}
    public static boolean getBoolean(String k){return switch(k){
        case "various_dialog_window_blur" -> blur;
        case "various_dialog_bg_blur_custom_enable" -> custom;
        case "various_dialog_bg_blur_blur_enabled" -> frost;
        default -> false;
    };}
    public static int getInt(String k,int d){return switch(k){
        case "various_dialog_window_blur_radius" -> radius;
        case "various_dialog_bg_blur_color" -> tint;
        case "various_dialog_bg_blur_corner_radius" -> corner;
        case "various_dialog_bg_blur_blur_radius" -> amount;
        default -> d;
    };}
}""",
    'io.github.lingqiqi5211.ezhooktool.core.MemberNotFoundException':
        'public final class MemberNotFoundException extends RuntimeException {}',
    'io.github.lingqiqi5211.ezhooktool.core.java.Methods': """
import android.graphics.drawable.Drawable;
import io.github.lingqiqi5211.ezhooktool.core.MemberNotFoundException;
public class Methods {
    public static boolean fail, integerOnly, failSetter;
    public static int floatCalls, integerCalls;
    public static int roots;
    @SuppressWarnings("unchecked")
    public static <T> T callMethod(Object target,String method,Object... args){
        if(method.equals("getViewRootImpl")){roots++;return (T)target;}
        if(method.equals("createBackgroundBlurDrawable")){
            if(fail)throw new IllegalArgumentException();
            return (T)new Drawable();
        }
        Drawable d=(Drawable)target;int v=((Number)args[0]).intValue();
        assert args.length==1;
        if(method.equals("setCornerRadius")){
            if(args[0] instanceof Float)floatCalls++;
            else if(args[0] instanceof Integer)integerCalls++;
            else throw new AssertionError();
            if(integerOnly!=(args[0] instanceof Integer))throw new MemberNotFoundException();
            if(failSetter)throw new IllegalStateException();
        }else assert args[0] instanceof Integer;
        switch(method){
            case "setColor" -> d.color=v;
            case "setCornerRadius" -> d.corner=v;
            case "setBlurRadius" -> d.radius=v;
            default -> throw new AssertionError();
        }
        return null;
    }
}""",
})
base=BASE+'base.BaseHook'
STUBS[base]=STUBS[base].replace('Controller {public', 'Controller {public Object mParentPanel;public').replace(
    'public static boolean missing;',"""
    public static boolean missing,legacy;
    public static class Old extends Controller {public void setupDialogPanel(android.content.res.Configuration c){}}
    public static class Current extends Controller {public void setupDialogPanel(int other){} public void updateDialogPanel(){}}
    public static IMethodHook panel;
    public static boolean setup;
    public static java.util.List<Runnable> cleanups=new java.util.ArrayList<>();
    public static void registerHotReloadCleanup(Runnable r){cleanups.add(r);}
    public static void unload(){cleanups.forEach(Runnable::run);cleanups.clear();}
    """).replace('null : Controller.class','null : (legacy ? Old.class : Current.class)').replace(
    'findAndHookMethod(Object... args){panels++;}',"""findAndHookMethod(Object... args){
        panels++;assert legacy&&args[1].equals("setupDialogPanel")&&args[2]==android.content.res.Configuration.class;
        setup=true;panel=(IMethodHook)args[3];
    }""").replace('hookAllMethods(Object... args){panels++;}',"""hookAllMethods(Object... args){
        panels++;
        if(args[1].equals("updateDialogPanel")){setup=false;panel=(IMethodHook)args[2];}
        else assert args[1].equals("updateParentPanelMarginByWindowInsets");
    }""")
STUBS[BASE+'base.PanelTest']="""
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Looper;
import android.os.Handler;
import android.view.View;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.app.Others.VariousSystemApps;
import io.github.lingqiqi5211.ezhooktool.core.java.Methods;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public class PanelTest {
    static void hook(int gravity,boolean custom,boolean window){
        BaseHook.panel=null;BaseHook.panels=0;BaseHook.constructor=null;
        PrefsBridge.gravity=gravity;PrefsBridge.custom=custom;PrefsBridge.blur=window;
        new VariousSystemApps().onPackageLoaded();
    }
    public static void main(String[] argv){
        BaseLoad.pkg="third.party";
        hook(0,true,false);assert BaseHook.panel==null;
        BaseLoad.pkg="com.android.settings";
        for(boolean integerOnly:new boolean[]{false,true})
        for(boolean legacy:new boolean[]{true,false})
        for(int gravity=0;gravity<=2;gravity++)
        for(boolean window:new boolean[]{true,false})
        for(boolean custom:new boolean[]{false,true})
        for(boolean frost:new boolean[]{false,true})
        for(boolean attached:new boolean[]{false,true}){
            Methods.integerOnly=integerOnly;
            Methods.floatCalls=Methods.integerCalls=0;
            BaseHook.legacy=legacy;Methods.roots=0;
            PrefsBridge.frost=frost;PrefsBridge.tint=frost?0xffffffff:0x8112aaff;
            PrefsBridge.corner=33;PrefsBridge.amount=79;
            hook(gravity,custom,window);
            assert (BaseHook.constructor!=null)==window;
            assert BaseHook.panels==((gravity==0)?(custom?1:0):2);
            if(BaseHook.panel==null)continue;
            assert BaseHook.setup==legacy;
            var controller=legacy?new BaseHook.Old():new BaseHook.Current();
            HookParam event=new HookParam(controller);
            BaseHook.panel.after(event);
            controller.mParentPanel="unexpected";BaseHook.panel.after(event);
            View v=new View();Drawable initial=v.background;controller.mParentPanel=v;
            if(attached)v.attach();
            BaseHook.panel.after(event);BaseHook.panel.after(event);
            assert v.layouts==(gravity==0?0:2);
            assert v.observers.size()==(custom?1:0);
            assert v.updates==(attached&&custom?1:0);
            if(!custom){assert v.background==initial;continue;}
            assert BaseHook.cleanups.size()==1;
            if(!attached)v.attach();
            assert v.updates==1&&v.background.corner==99&&v.background.color==PrefsBridge.tint;
            assert (v.background instanceof GradientDrawable)==!frost;
            assert v.background.radius==(frost?79:0)&&Methods.roots==(frost?1:0);
            assert Methods.floatCalls==(frost?1:0);
            assert Methods.integerCalls==(frost&&integerOnly?1:0);
            v.detach();assert v.background==initial;
            v.attach();assert v.updates==3;
            Drawable foreign=new Drawable();v.setBackground(foreign);
            v.detach();assert v.background==foreign;
            v.attach();assert v.background!=foreign;
            if(frost){
                Drawable direct=com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.BlurUtils.createBlurDrawable(v,74,48,0xff16cb7d);
                assert direct!=null&&direct.corner==48&&direct.color==0xff16cb7d&&direct.radius==74;
                View rejected=new View();rejected.attach();Drawable original=rejected.background;
                controller.mParentPanel=rejected;Methods.failSetter=true;int old=Methods.integerCalls;
                BaseHook.panel.after(event);Methods.failSetter=false;
                assert rejected.background==original&&Methods.integerCalls==old+(integerOnly?1:0);
                View missing=new View();missing.attach();Drawable stock=missing.background;
                controller.mParentPanel=missing;Methods.fail=true;BaseHook.panel.after(event);
                assert missing.background==stock;Methods.fail=false;
                BaseHook.panel.after(event);assert missing.background!=stock;
                assert BaseHook.cleanups.size()==1;
            }
            Looper.worker=attached;BaseHook.unload();Looper.worker=false;
            if(attached){assert Handler.task!=null;Handler.task.run();Handler.task=null;}
            assert v.background==foreign&&v.observers.isEmpty();
            controller.mParentPanel=v;BaseHook.panel.after(event);assert v.background==foreign&&v.observers.isEmpty();
        }
        System.out.println("PASS 192 production panel cases: float and int corner setters, both controller signatures, gravity, backdrop, tint, blur, attachment, ownership and reload");
    }
}
"""

def main():
    with tempfile.TemporaryDirectory() as tmp:
        files=[]
        for name,body in STUBS.items():
            pkg,_,cls=name.rpartition('.')
            f=Path(tmp)/(cls+'.java')
            f.write_text(f'package {pkg};\n{body}\n',encoding='utf8')
            files.append(f)
        for name in ('app.Others.VariousSystemApps','rules.various.dialog.DialogCustom',
                     'rules.various.dialog.DialogPanelBackground','utils.hookapi.blur.BlurUtils'):
            files.append(JAVA/((BASE+name).replace('.','/')+'.java'))
        subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',tmp,*files],check=True)
        subprocess.run(['java','-ea','-cp',tmp,BASE+'base.PanelTest'],check=True)

if __name__=='__main__':
    main()
