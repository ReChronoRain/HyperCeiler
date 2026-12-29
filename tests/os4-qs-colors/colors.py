#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the actual plugin color callbacks on a host JVM using small view doubles."""
from pathlib import Path
import subprocess
import tempfile

HOOK = 'com.sevtinge.hyperceiler.libhook'
API = 'io.github.lingqiqi5211.ezhooktool.xposed'
QS = HOOK + '.rules.systemui.plugin.systemui'
TILES = 'miui.systemui.controlcenter.qs.tileview'
REPO = Path(__file__).resolve().parents[2]
SOURCE = REPO / 'library/libhook/src/main/java' / QS.replace('.', '/') / 'QSPluginColors.java'


def test(root):
    def source(path, body):
        package, name = path.rsplit('.', 1)
        target = root / package.replace('.', '/') / (name + '.java')
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text('package ' + package + ';\n' + body, encoding='utf8')

    source('android.graphics.drawable.Drawable', """
public class Drawable {
    public boolean isolated;
    public int color;
    public Drawable mutate(){ isolated = true; return this; }
    public void setTint(int value){ if (!isolated) throw new AssertionError(); color = value; }
}
""")
    source('android.graphics.drawable.GradientDrawable', """
public class GradientDrawable extends Drawable {
    public int fill = 0xebffffff;
    public int count;
    public boolean gradient, stateful, tintList, noFill;
    public int[] getColors(){return gradient ? new int[]{4, 9} : null;}
    public final class Color {
        public int getDefaultColor(){return fill;}
        public boolean isStateful(){return tintList;}
    }
    public Color getColor(){return noFill ? null : new Color();}
    public boolean isStateful(){return stateful;}
    public void setColor(int c){assert isolated; count++; fill=c;}
}
""")
    source('android.widget.ImageView', """
import android.graphics.drawable.Drawable;
public class ImageView {
    public Drawable icon = new Drawable();
    public Drawable getDrawable(){ return icon; }
}
""")
    source('android.widget.TextView', """
public class TextView {
    public int color;
    public void setTextColor(int value){ color = value; }
}
""")
    source('com.android.systemui.plugins.qs.QSTile', """
public class QSTile { public static class State { public int state, activeBgColor; }
    public static class TrafficState extends State { public boolean warning; } }
""")
    source(API + '.common.HookParam', """
public class HookParam {
    public Object owner, result;
    public Object[] args;
    public Object getThisObject(){ return owner; }
    public Object getResult(){ return result; }
    public Object[] getArgs(){ return args; }
    public void setResult(Object v){ result = v; }
}
""")
    imports = """
import android.graphics.drawable.Drawable;
import android.widget.*;
import com.android.systemui.plugins.qs.QSTile.State;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
"""
    source(API + '.java.IMethodHook', imports + """
public interface IMethodHook { void after(HookParam p); }
""")
    source(HOOK + '.base.BaseHook', imports + """
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import java.util.HashMap;
import java.lang.reflect.Method;
public class BaseHook {
    public static final HashMap<String,IMethodHook> hooks = new HashMap<>();
    public static int getIntField(Object v, String key) {
        if ("activeBgColor".equals(key)) return ((State)v).activeBgColor;
        assert "state".equals(key);
        return ((State)v).state;
    }
    public static boolean getBooleanField(Object v, String key) {
        try { return v.getClass().getField(key).getBoolean(v); }
        catch(Exception e) { throw new AssertionError(e); }
    }
    public static void hookMethod(Method m, IMethodHook h) {
        assert hooks.putIfAbsent(m.getName(),h) == null;
    }
    public static Object fire(Object owner,String method,Object result,Object... args) {
        HookParam p = new HookParam();
        p.owner=owner; p.result=result; p.args=args;
        hooks.get(method).after(p);
        return p.result;
    }
}
""")
    source(TILES + '.QSTileItemIconView', imports + """
public class QSTileItemIconView {
    public boolean card, isDetailTile;
    public State state;
    private boolean getApplyBlendStyle(){ return true; }
    private Drawable getActiveBackgroundDrawable(State state){ return null; }
    private void drawableTint(State state, Drawable drawable){}
}
""")
    source(TILES + '.QSCardItemIconView', imports + """
public class QSCardItemIconView {
    public ImageView image = new ImageView();
    public ImageView getIconView(){ return image; }
    public void setIcon(State state,boolean changed){}
}
""")
    source(TILES + '.QSCardItemView', imports + """
public class QSCardItemView {
    public static class Binding {
        public TextView title = new TextView(), status = new TextView();
    }
    public State state;
    public Binding binding = new Binding();
    private Binding getBinding(){ return binding; }
    private void setEnabledBg(Drawable value){}
    private boolean getBackgroundBlendEnabled(){ return true; }
    public void updateState(State s, boolean a, boolean b){}
}
""")
    source(QS + '.ColorTest', imports + """
import miui.systemui.controlcenter.qs.tileview.*;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.*;
public class ColorTest {
    public static void main(String[] unused) {
        var absent = new ClassLoader(null){};
        assert !QSPluginColors.installSmall(absent,11,12);
        assert !QSPluginColors.installCard(absent,21,22);
        assert hooks.isEmpty();
        var loader = ColorTest.class.getClassLoader();
        assert QSPluginColors.installSmall(loader,11,12);
        assert QSPluginColors.installCard(loader,21,22);
        var tile = new QSTileItemIconView();
        var card = new QSCardItemView();
        var icon = new QSCardItemIconView();
        var s = new State();
        assert (boolean) fire(card,"getBackgroundBlendEnabled",true);
        assert (boolean) fire(tile,"getApplyBlendStyle",true);
        tile.state=card.state=s;
        for (int state : new int[]{0,1,2,1,2}) {
            s.state=state;
            var glyph = new Drawable();
            icon.image = new ImageView();
            card.binding = new QSCardItemView.Binding();
            fire(tile,"drawableTint",null,s,glyph);
            fire(icon,"setIcon",null,s,false);
            fire(card,"updateState",null,s,false,false);
            boolean on = state==2;
            assert (boolean)fire(tile,"getApplyBlendStyle",true) == !on;
            assert (boolean)fire(card,"getBackgroundBlendEnabled",true) == !on;
            assert !(boolean)fire(card,"getBackgroundBlendEnabled",false);
            assert glyph.color==(on?12:0);
            assert icon.image.icon.color==(on?22:0);
            assert card.binding.title.color==(on?22:0);
            assert card.binding.status.color==(on?22:0);
        }
        var a=new Drawable();
        var b=new Drawable();
        assert fire(tile,"getActiveBackgroundDrawable",a,s)==a;
        fire(card,"setEnabledBg",null,b);
        assert a.color==11 && b.color==21;
        s.state=2;
        var plain=new android.graphics.drawable.GradientDrawable();
        for(int i=0;i<2000;i++) fire(tile,"getActiveBackgroundDrawable",plain,s);
        assert plain.isolated && plain.count==1 && plain.fill==11 && plain.color==0;
        for(int i=0;i<4;i++) {
            var other=new android.graphics.drawable.GradientDrawable();
            other.gradient=i==0;
            other.stateful=i==1;
            other.tintList=i==2;
            other.noFill=i==3;
            fire(tile,"getActiveBackgroundDrawable",other,s);
            assert other.fill==0xebffffff && other.count==0 && other.color==11;
        }
        for(int color:new int[]{0xffcc2266,0x80cc2266,-1}) {
            hooks.clear();
            assert QSPluginColors.installSmall(loader,color,12);
            var drawable=new android.graphics.drawable.GradientDrawable();
            fire(tile,"getActiveBackgroundDrawable",drawable,s);
            if(color==-1) assert drawable.color==-1 && drawable.count==0;
            else assert drawable.fill==color && drawable.count==1 && drawable.color==0;
        }
        hooks.clear();
        assert QSPluginColors.installSmall(loader,11,12);
        assert QSPluginColors.installCard(loader,21,22);
        var warning = new com.android.systemui.plugins.qs.QSTile.TrafficState();
        warning.state=2;
        warning.warning=true;
        card.binding.status.color=77;
        fire(card,"updateState",null,warning,true,false);
        assert card.binding.status.color==77;
        s.activeBgColor=1;
        var alert = new Drawable();
        fire(tile,"getActiveBackgroundDrawable",alert,s);
        assert alert.color==0 && (boolean)fire(tile,"getApplyBlendStyle",true);
        s.activeBgColor=0;
        tile.isDetailTile=true;
        assert (boolean)fire(tile,"getApplyBlendStyle",true);
        tile.isDetailTile=false;
        tile.card=true;
        assert (boolean)fire(tile,"getApplyBlendStyle",true);
        tile.card=false;
        hooks.clear();
        QSPluginColors.installShape(QSTileItemIconView.class);
        s.state=1;
        assert !(boolean)fire(tile,"getApplyBlendStyle",true);
        s.state=2;
        hooks.clear();
        assert QSPluginColors.installSmall(loader,11,12);
        assert QSPluginColors.installCard(loader,21,22);
        card.binding=null;
        icon.image=null;
        fire(card,"updateState",null,s,false,false);
        fire(icon,"setIcon",null,s,false);
        fire(tile,"getActiveBackgroundDrawable",null,s);
    }
}
""")
    subprocess.run(['javac', '-encoding', 'UTF-8', '--release', '17', '-d', root, SOURCE,
                    *root.rglob('*.java')], check=True)
    subprocess.run(['java', '-ea', '-cp', root, QS + '.ColorTest'], check=True)


if __name__ == '__main__':
    with tempfile.TemporaryDirectory() as work:
        test(Path(work))
    print('PASS plugin selection, enabled layers, glyphs, card labels, state and null handling')
