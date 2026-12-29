#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Desktop JVM regression for MIUIX's three-state title and the legacy fallback."""
from pathlib import Path
from tempfile import TemporaryDirectory
import argparse,subprocess

RULE="com.sevtinge.hyperceiler.libhook.rules.various.system.CollapseMiuiTitle"
FILES={
"android.app.Dialog":"public class Dialog {}",
"android.view.View":"public class View {}",
"android.os.Build":"public class Build {public static class VERSION {public static int SDK_INT=37;}}",
"com.sevtinge.hyperceiler.common.utils.PrefsBridge":"""
public class PrefsBridge {
  public static int value;
  public static int getStringAsInt(String key,int fallback) {
    if(!"various_collapse_miui_title".equals(key)) throw new AssertionError();
    return value;
  }
}
""",
"io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam":"""
public record HookParam(Object receiver,Object[] args){
  public Object getThisObject(){return receiver;}
  public Object[] getArgs(){return args;}
}
""",
"io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook":"""
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public interface IMethodHook { void after(HookParam p); }
""",
"com.sevtinge.hyperceiler.libhook.base.BaseHook":"""
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import java.util.*;
import test.Check;
public abstract class BaseHook {
  public static String pkg="com.android.settings";
  public static boolean medium=true;
  public static final Map<Class<?>,IMethodHook> hooks=new HashMap<>();
  public String getPackageName(){return pkg;}
  public abstract void init();
  public static Class<?> findClassIfExists(String name) {
    return switch(name){
      case "miuix.appcompat.internal.app.widget.ActionBarImpl" -> Check.Owner.class;
      case "miuix.appcompat.internal.app.widget.ActionBarView" -> medium ? Check.Extended.class : Check.Old.class;
      case "miui.app.ActionBar" -> medium ? null : Check.Old.class;
      default -> null;
    };
  }
  public static List<Object> hookAllConstructors(Class<?> c, IMethodHook callback) {
    if(hooks.put(c,callback)!=null)throw new AssertionError();
    return List.of(callback);
  }
  public static Object getStaticObjectField(Class<?> cls,String name) {
    return name.equals("STATE_COLLAPSE") ? 0 : 1;
  }
  public static void setIntField(Object o,String s,int i){throw new AssertionError();}
  public static void setBooleanField(Object o,String s,boolean b){throw new AssertionError();}
  public static Object callMethod(Object o,String method,Object...args){
    if(method.equals("setExpandState"))((Check.Old)o).value=(Integer)args[0];
    else if(method.equals("setResizable"))((Check.Old)o).resizable=(Boolean)args[0];
    else throw new AssertionError();
    return null;
  }
}
""",
"test.Check":"""
import android.view.View;
import android.os.Build;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import com.sevtinge.hyperceiler.libhook.rules.various.system.CollapseMiuiTitle;

public class Check {
  public static class Old extends View {public int value=-1;public boolean resizable=true;}
  public static class Extended extends Old {
    boolean user;
    Extended(){value=2;}
    public View getTitleView(int index){return this;}
    private boolean isMediumTitleState(){return value==1;}
    void applyLayoutStrategy(){
      if(!user){
        // Full-screen portrait: the common strategy returns (expandState = 2, resizable = true).
        if(!resizable)value=2;
        resizable=true;
      }
    }
  }
  public static class Owner {
    public Extended view=new Extended();
    public View getActionBarView(){return view;}
    public void setExpandState(int state,boolean animate,boolean apply){
      require(!animate && apply && (state==0 || state==2),"wrong state");
      view.value=state;view.user=true;
    }
    public void setResizable(boolean enabled){view.resizable=enabled;}
  }
  static void require(boolean ok,String why){if(!ok)throw new AssertionError(why);}
  static void setup(int opt){BaseHook.hooks.clear();PrefsBridge.value=opt;new CollapseMiuiTitle().init();}
  public static void main(String[] args) {
    for(int opt=1;opt<=4;opt++) {
      setup(opt);Owner b=new Owner();
      var callback=BaseHook.hooks.get(Owner.class);
      if(callback!=null)callback.after(new HookParam(b,new Object[]{new Object()}));
      else BaseHook.hooks.get(Extended.class).after(new HookParam(b.view,new Object[]{new Object()}));
      b.view.applyLayoutStrategy();
      require(b.view.value==(opt%2==1?0:2) && b.view.resizable==(opt<=2),"initial state lost at pre-draw, option "+opt);
      require(BaseHook.hooks.size()==1,"double registration");
      var dialog=new Owner();
      callback.after(new HookParam(dialog,new Object[]{new android.app.Dialog()}));
      require(!dialog.view.user,"dialog affected");
      var broken=new Owner();broken.view=null;
      callback.after(new HookParam(broken,new Object[]{new Object()}));
    }
    for(int opt:new int[]{-1,0,5}){setup(opt);require(BaseHook.hooks.isEmpty(),"unknown option");}
    BaseHook.medium=false;
    for(int opt=1;opt<=4;opt++){
      setup(opt);
      Old legacy=new Old();
      BaseHook.hooks.get(Old.class).after(new HookParam(legacy,new Object[]{}));
      require(legacy.value==(opt%2==1?0:1) && legacy.resizable==(opt<=2),"older MIUIX");
    }
    BaseHook.medium=true;
    Build.VERSION.SDK_INT=36;setup(1);
    require(!BaseHook.hooks.containsKey(Owner.class),"SDK fallback");
    Build.VERSION.SDK_INT=37;BaseHook.pkg="com.android.fileexplorer";setup(1);
    require(!BaseHook.hooks.containsKey(Owner.class),"other package");
    System.out.println("Title state, pre-draw, fixed modes, dialog exclusion and legacy checks passed");
  }
}
"""}

if __name__=="__main__":
    ap=argparse.ArgumentParser()
    ap.add_argument('source',type=Path,nargs='?')
    args=ap.parse_args()
    src=args.source or (Path(__file__).resolve().parents[2]/'library/libhook/src/main/java'/
                        (RULE.replace('.','/')+'.java'))
    with TemporaryDirectory() as folder:
        files=[src.resolve(strict=True)]
        for name,text in FILES.items():
            p=Path(folder)/(name.replace('.','/')+'.java')
            p.parent.mkdir(exist_ok=True,parents=True)
            p.write_text('package '+name.rsplit('.',1)[0]+';\n'+text,encoding='utf8')
            files.append(p)
        subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',folder,*files],cwd=folder,check=True)
        subprocess.run(['java','-cp',folder,'test.Check'],cwd=folder,check=True)
