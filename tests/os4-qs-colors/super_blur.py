# SPDX-License-Identifier: AGPL-3.0-or-later
"""Exercise the production tile material callbacks using only a JDK and local doubles."""
from pathlib import Path
import subprocess, tempfile

here = Path(__file__).resolve().parent
hook = "com.sevtinge.hyperceiler.libhook"
qs = hook + ".rules.systemui.plugin.systemui"
src = here / "QsTileSuperBlur.java"
if not src.is_file():
    src = here.parents[1] / "library/libhook/src/main/java" / qs.replace(".", "/") / src.name
api = "io.github.lingqiqi5211.ezhooktool.xposed"
cc = "miui.systemui.controlcenter"
tile = cc + ".qs.tileview"

def test(tmp):
    def put(full, body):
        name, cls = full.rsplit(".", 1)
        path = tmp / (cls + ".java")
        path.write_text("package " + name + ";\n" + body, encoding="utf8")

    put("android.graphics.Point", "public record Point(int x, int y) {}")
    put("android.content.res.Configuration", """
public class Configuration {
    public int seq;
    public Configuration(){}
    public Configuration(Configuration c){seq=c.seq;}
    public boolean equals(Object v){return v instanceof Configuration c && c.seq==seq;}
}""")
    put("android.content.res.Resources", """
public class Resources {
    public static class NotFoundException extends RuntimeException {}
    public final Configuration cfg = new Configuration();
    public int queries, errors;
    public Configuration getConfiguration(){return cfg;}
    public int getIdentifier(String name,String type,String pkg){
        queries++;
        assert type.equals("array") && pkg.equals("fixture");
        if(errors==1)return 0;
        return switch(name){case "miui_seekbar_fg_blend_colors_collapsed"->1;
            case "cc_tile_default_blend_colors"->2; default->throw new AssertionError();};
    }
    public int[] getIntArray(int id){
        if(errors==2)return new int[]{3};
        if(errors==3)throw new NotFoundException();
        return id==1?new int[]{11,100,22,106,33,3}:new int[]{44,100,55,106};
    }
}""")
    put("android.content.Context", """
import android.content.res.Resources;
public class Context {
    final Resources res = new Resources();
    public Resources getResources(){return res;}
    public String getPackageName(){return "fixture";}
}""")
    put("android.view.View", """
import android.content.Context;
public class View { public Context ctx=new Context(); public Context getContext(){return ctx;} }
""")
    put("fixture.State", "public class State {public int state=2,activeBgColor; public boolean disabledByPolicy;}")
    put(api+".common.HookParam", """
public record HookParam(Object owner,Object[] args,Throwable failure) {
    public Object getThisObject(){return owner;}
    public Object[] getArgs(){return args;}
    public Throwable getThrowable(){return failure;}
}""")
    put(api+".java.IMethodHook", "public interface IMethodHook {void after("+api+".common.HookParam p);}")
    put(hook+".BuildConfig", "public class BuildConfig {public static final boolean DEBUG=false;}")
    put(hook+".base.HookDiagnostics", "public class HookDiagnostics {public static void event(String... args){throw new AssertionError();}}")
    put(hook+".base.BaseHook", """
import java.lang.reflect.Method;
import java.util.*;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public class BaseHook {
    public static final Map<String,IMethodHook> hooks=new HashMap<>();
    public static void hookMethod(Method key,IMethodHook handler){
        assert hooks.putIfAbsent(key.getName(),handler)==null;
    }
    public static void fire(Object owner,String name,Throwable t,Object... args) {
        hooks.get(name).after(new HookParam(owner,args,t));
    }
}""")
    put(cc+".utils.ControlCenterUtils", """
import android.content.Context;
public final class ControlCenterUtils {
    public static boolean open=true;
    public static boolean getBackgroundMaterialOpenedWithoutSuperPower(Context c){return open;}
}""")
    put("miui.systemui.util.MiBlurCompat", """
import java.util.*;
import android.view.View;
import android.graphics.Point;
public class MiBlurCompat {
    public static int calls;
    public static View target;
    public static ArrayList<Point> values;
    public static boolean fail;
    public static boolean setMiBackgroundBlendColorConfig(View x, ArrayList<Point> p){
        if(fail)throw new IllegalStateException();
        calls++; target=x; values=p; return true;
    }
}""")
    util="miui.systemui.util."
    put(util+"ColorBlendToken","public enum ColorBlendToken {OFF, ON}")
    put(util+"BionicsToken","public enum BionicsToken {NORMAL, ORIGINAL, COLLAPSED_OPEN}")
    put(util+"LightParams","public class LightParams {}")
    put(util+"MiuiColorBlendToken","""
public class MiuiColorBlendToken {
    public static final MiuiColorBlendToken INSTANCE=new MiuiColorBlendToken();
    public ColorBlendToken getCC_TILE_DEFAULT_BLEND_COLORS(){ return ColorBlendToken.OFF; }
    public ColorBlendToken getCC_TILE_ON_BLEND_COLORS(){ return ColorBlendToken.ON; }
}""")
    put(util+"MiBackgroundStyle","""
import android.view.View;
public final class MiBackgroundStyle {
    public static final MiBackgroundStyle INSTANCE=new MiBackgroundStyle();
    public static boolean enabled, unavailable, fail;
    public static int calls, normalReads, activeReads;
    public static View last;
    public static LightParams lights;
    public static boolean isBionicsMode(){return enabled;}
    public BionicsToken getDEFAULT_GLASS_TOKEN(){normalReads++; return BionicsToken.NORMAL;}
    public BionicsToken getVOLUMPANEL_COLLAPSED_OPEN_GLASS_TOKEN(){activeReads++; return unavailable?null:BionicsToken.COLLAPSED_OPEN;}
    public static void setMiBackgroundStyle(View target,ColorBlendToken off,ColorBlendToken on,float fg,
            BionicsToken from,BionicsToken to,float progress,boolean a,boolean b,float press,LightParams light){
        if(!enabled || off!=ColorBlendToken.OFF || on!=ColorBlendToken.ON || fg!=1f ||
            from!=BionicsToken.NORMAL || to!=BionicsToken.COLLAPSED_OPEN ||
            progress!=1f || !a || !b || press!=0f || light==null) throw new AssertionError("unexpected");
        if(fail)throw new IllegalStateException("vendor");
        last=target;lights=light;calls++;
    }
}""")
    common="""
import android.view.View;
import android.content.Context;
import fixture.State;
"""
    put(tile+".QSTileItemIconView",common+"""
public class QSTileItemIconView extends View {
    public miui.systemui.util.LightParams currentLightParams=new miui.systemui.util.LightParams();
    public boolean card,isDetailTile,restricted,enabled=true;
    public State state=new State();
    public View icon=new View();
    public Context pluginContext=new Context();
    private boolean isRestrictedState(){return restricted;}
    private boolean getApplyBlendStyle(){return enabled;}
    private void applyTileBackgroundStyle(float progress,float light){}
}""")
    put(tile+".QSCardItemView",common+"""
public class QSCardItemView extends View {
    public State state=new State();
    public boolean restricted, enabled=true;
    private boolean isRestrictedState(){return restricted;}
    private boolean getBackgroundBlendEnabled(){return enabled;}
    private void updateBlurBlendBackground(boolean animated){}
    private void animateMaterialBackground(float progress){}
}""")
    put(qs+".Check",common+"""
import java.util.*;
import android.graphics.Point;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.fire;
import miui.systemui.controlcenter.qs.tileview.*;
import miui.systemui.util.MiBackgroundStyle;
import miui.systemui.util.LightParams;
import miui.systemui.controlcenter.utils.ControlCenterUtils;
import static miui.systemui.util.MiBlurCompat.*;
public class Check {
    static final String SMALL="applyTileBackgroundStyle", BIG="updateBlurBlendBackground", ANIM="animateMaterialBackground";
    static void run(Object v,float progress){fire(v,SMALL,null,progress,0f);}
    public static void main(String[] args){
        ClassLoader loader=Check.class.getClassLoader();
        QsTileSuperBlur.initQsTileSuperBlur(loader);
        assert BaseHook.hooks.keySet().equals(Set.of(SMALL,BIG,ANIM));
        var small=new QSTileItemIconView();
        var r=small.pluginContext.getResources();
        run(small,1f);
        assert calls==1 && target==small.icon && values.equals(List.of(new Point(11,100),new Point(22,106),new Point(33,3)));
        var active=values;
        for(int i=0;i<2000;i++)run(small,1f);
        assert queries(small)==0 && r.queries==2 && values==active && calls==2001;
        run(small,0f);run(small,.9f);run(small,Float.NaN);
        fire(small,SMALL,null,1f,0.5f);
        fire(small,SMALL,new RuntimeException(),1f,0f);
        small.card=true;run(small,1f);small.card=false;
        small.isDetailTile=true;run(small,1f);small.isDetailTile=false;
        small.restricted=true;run(small,1f);small.restricted=false;
        small.enabled=false;run(small,1f);small.enabled=true;
        small.state.activeBgColor=1;run(small,1f);small.state.activeBgColor=0;
        small.state.disabledByPolicy=true;run(small,1f);small.state.disabledByPolicy=false;
        ControlCenterUtils.open=false;run(small,1f);ControlCenterUtils.open=true;
        small.state.state=0;run(small,0f);
        small.state=null;run(small,1f);small.state=new State();
        fail=true;run(small,1f);fail=false;
        assert calls==2001;
        small.state.state=1;
        run(small,0f);
        assert values.equals(List.of(new Point(44,100),new Point(55,106))) && calls==2002;
        for(int error : new int[]{1,2,3}){r.errors=error; r.cfg.seq++; run(small,0f);}
        assert calls==2002;
        r.cfg.seq++;r.errors=0;small.state.state=2;run(small,1f);
        assert calls==2003 && values!=active && values.equals(active);
        var large=new QSCardItemView();
        fire(large,BIG,null,false);
        assert calls==2004 && target==large && values.equals(active);
        fire(large,ANIM,null,.5f);
        large.restricted=true;fire(large,ANIM,null,1f);large.restricted=false;
        large.enabled=false;fire(large,BIG,null,false);large.enabled=true;
        ControlCenterUtils.open=false;fire(large,BIG,null,false);ControlCenterUtils.open=true;
        assert calls==2004;
        large.state.state=1;fire(large,ANIM,null,1f);
        assert calls==2005 && values.get(0).equals(new Point(44,100));
        assert MiBackgroundStyle.calls==0;
        MiBackgroundStyle.enabled=true;
        int baselineQueries=r.queries;
        assert MiBackgroundStyle.normalReads==0 && MiBackgroundStyle.activeReads==0;
        MiBackgroundStyle.unavailable=true;run(small,1f);MiBackgroundStyle.unavailable=false;
        assert MiBackgroundStyle.calls==0 && calls==2005;
        assert MiBackgroundStyle.normalReads==1 && MiBackgroundStyle.activeReads==1;
        for(int i=0;i<2000;i++)run(small,1f);
        assert MiBackgroundStyle.calls==2000 && MiBackgroundStyle.last==small.icon : "missing ordinary Bionics endpoint";
        assert MiBackgroundStyle.lights==small.currentLightParams;
        assert calls==2005 && r.queries==baselineQueries;
        assert MiBackgroundStyle.normalReads==2 && MiBackgroundStyle.activeReads==2 : "repeated glass lookup";
        run(small,0f);run(small,.9f);run(small,Float.NaN);
        fire(small,SMALL,null,1f,0.5f);
        fire(small,SMALL,new RuntimeException(),1f,0f);
        small.card=true;run(small,1f);small.card=false;
        small.isDetailTile=true;run(small,1f);small.isDetailTile=false;
        small.restricted=true;run(small,1f);small.restricted=false;
        small.enabled=false;run(small,1f);small.enabled=true;
        small.state.activeBgColor=1;run(small,1f);small.state.activeBgColor=0;
        small.state.disabledByPolicy=true;run(small,1f);small.state.disabledByPolicy=false;
        ControlCenterUtils.open=false;run(small,1f);ControlCenterUtils.open=true;
        small.state.state=1;run(small,0f);small.state.state=2;
        small.currentLightParams=null;run(small,1f);
        small.currentLightParams=new LightParams();
        small.icon=null;run(small,1f);small.icon=new View();
        MiBackgroundStyle.fail=true;run(small,1f);MiBackgroundStyle.fail=false;
        assert MiBackgroundStyle.calls==2000 && calls==2005;
        run(small,1f);
        assert MiBackgroundStyle.calls==2001 && MiBackgroundStyle.last==small.icon;
        assert MiBackgroundStyle.lights==small.currentLightParams && calls==2005;
        assert MiBackgroundStyle.normalReads==2 && MiBackgroundStyle.activeReads==2;
        fire(large,BIG,null,false);
        assert MiBackgroundStyle.calls==2001 && calls==2006 && target==large;
        MiBackgroundStyle.enabled=false;
        run(small,1f);
        assert MiBackgroundStyle.calls==2001 && calls==2007 && target==small.icon;
        for(String missing : List.of("MiBackgroundStyle","MiuiColorBlendToken")){
            BaseHook.hooks.clear();
            QsTileSuperBlur.initQsTileSuperBlur(new ClassLoader(loader){
                public Class<?> loadClass(String name)throws ClassNotFoundException{
                    if(name.endsWith(missing))throw new ClassNotFoundException();
                    return super.loadClass(name);
                }
            });
            assert BaseHook.hooks.size()==3;
            int old=calls;
            run(small,1f);
            assert MiBackgroundStyle.calls==2001 && calls==old+1;
        }
        System.out.println("PASS Bionics active endpoint x2000, original light object, no palette requests, target only, null/guards/vendor error, Classic after mode switch, unchanged card");
        for(String absent:List.of("QSCardItemView","QSTileItemIconView","MiBlurCompat")){
            BaseHook.hooks.clear();
            QsTileSuperBlur.initQsTileSuperBlur(new ClassLoader(loader){
                public Class<?> loadClass(String name)throws ClassNotFoundException{
                    if(name.endsWith(absent))throw new ClassNotFoundException();
                    return super.loadClass(name);
                }
            });
            assert BaseHook.hooks.size()==(absent.equals("QSCardItemView")?1:absent.equals("QSTileItemIconView")?2:0);
        }
        System.out.println("PASS 3 hooks, 2 palettes, 2000 cached frames, plugin resources, unavailable/restricted/disabled/animation, config refresh, partial loaders");
    }
    static int queries(View v){return v.getContext().getResources().queries;}
}""")
    subprocess.run(["javac","--release","17","-encoding","UTF-8","-d",tmp,src,*tmp.glob("*.java")],check=True)
    subprocess.run(["java","-ea","-cp",tmp,qs+".Check"],check=True)

if __name__=="__main__":
    with tempfile.TemporaryDirectory() as d:test(Path(d))
