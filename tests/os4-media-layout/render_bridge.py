# SPDX-License-Identifier: AGPL-3.0-or-later
"""Local-only Java host regression, no Android runtime needed."""
import subprocess,tempfile
from pathlib import Path
root=Path(__file__).resolve().parent
plugin=root.parents[1]/"library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/rules/systemui/controlcenter/media3"
if (root/'MediaRenderBridge.java').exists():plugin=root
assert (plugin/'MediaRenderBridge.java').is_file()
kotlin=(plugin/'MediaSeekBar.kt').read_text(encoding='utf8')
assert 'bridge.rendered(' in kotlin and 'bridge.detaching(' in kotlin and 'bridge.attached(' in kotlin
assert kotlin.index('hookMethod(bridge.render') < kotlin.index('hookMethod(bridge.attach')
assert kotlin.index('hookMethod(bridge.detach') < kotlin.index('hookMethod(bridge.attach')
assert 'if (bridge == null) initNcLegacyProgress()' in kotlin and 'initDynamicIsland()' in kotlin
pkg="com.android.systemui.statusbar.notification.mediacontrol"
app="com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3"
vm="com.android.systemui.media.controls.ui.viewmodel"
mi="miuix.miuixbasewidget.widget"
assert 'MediaRenderBridge.probeIsland(binder)' in kotlin
assert 'MediaTrackHeight.probe(miuiMediaViewControllerImpl)' in kotlin
assert 'track.apply(param.thisObject, param.args[0], ncProgressThickness)' in kotlin
assert 'MediaTrackHeight.probeIsland(miuiIslandMediaViewBinderImpl)' in kotlin
assert 'tracks[i].apply(param.thisObject, param.args[i], diProgressThickness)' in kotlin
assert '!isDynamicIsland -> notificationTrackHeight(origSeekBar)' in kotlin
assert 'isMoreHyperOSVersion(4f) -> MediaTrackHeight.islandPixels(diProgressThickness, resources.displayMetrics.density)' in kotlin
assert 'else -> (diProgressThickness * 8).dp' in kotlin
assert 'applyProgressHeight(seekBar, notificationTrackHeight(seekBar))' in kotlin
xml=root.parents[1]/"library/core/src/main/res/xml/system_ui_control_center_media_cards.xml"
if xml.exists():
    import xml.etree.ElementTree as ET
    key='prefs_key_system_ui_control_center_media_control_progress_thickness'
    slider,=[x for x in ET.parse(xml).iter() if x.get('{http://schemas.android.com/apk/res/android}key')==key]
    attrs={k.rsplit('}',1)[-1]:v for k,v in slider.attrib.items()}
    assert [attrs[k] for k in ['minValue','defaultValue','maxValue','dividerValue','format']]==['20','80','110','10','%.1f dp']
    island = xml.with_name("system_ui_status_bar_island_media_card.xml")
    key = 'prefs_key_system_ui_island_media_control_progress_thickness'
    slider, = [x for x in ET.parse(island).iter() if x.get('{http://schemas.android.com/apk/res/android}key') == key]
    attrs = {k.rsplit('}', 1)[-1]: v for k, v in slider.attrib.items()}
    assert [attrs[k] for k in ['minValue', 'defaultValue', 'maxValue', 'format']] == ['2', '6', '14', '%s dp']
    assert attrs.get('dividerValue', '1') == '1'
assert kotlin.index('hookMethod(methods.render') < kotlin.index('hookMethod(methods.attach')
assert kotlin.index('hookMethod(methods.detach') < kotlin.index('hookMethod(methods.attach')
assert 'Modifier.isStatic(it.modifiers)' in kotlin and 'onProgressChanged(holder, vmProgress, true)' in kotlin
di='com.android.systemui.statusbar.notification.mediaisland'
source={
"android.os.Looper":"""
public class Looper {
    public static final Looper MAIN=new Looper();
    public static Looper mine=MAIN;
    public static Looper myLooper(){return mine;}
    public static Looper getMainLooper(){return MAIN;}
}""",
"android.widget.SeekBar":"""
public class SeekBar {
    public interface OnSeekBarChangeListener {void onProgressChanged(SeekBar bar,int value,boolean user);}
    public OnSeekBarChangeListener listener;
    public boolean enabled=true, pressed;
    public float density=523f/160;
    public int invalidations;
    private int low=20, high=20;
    public int getMinHeight(){return low;}
    public int getMaxHeight(){return high;}
    public void setMaxHeight(int px){high=px;}
    public void setMinHeight(int px){low=px;}
    public boolean fail;
    public SeekBar getResources(){return this;}
    public SeekBar getDisplayMetrics(){return this;}
    public void invalidate(){if(fail)throw new IllegalStateException();invalidations++;}
    public int max=100, progress=0, writes;
    public Object parent;
    public int visibility;
    public void setVisibility(int v){ visibility=v; }
    public int getVisibility(){return visibility;}
    public int getMax(){return max;}
    public int getProgress(){return progress;}
    public Object getParent(){return parent;}
    public boolean isPressed(){return pressed;}
    public boolean isEnabled(){return enabled;}
    public void setEnabled(boolean b){enabled=b;writes++;}
    public void setMax(int n){max=n;progress=Math.min(progress,max);writes++;}
    public void setProgress(int n){progress=Math.min(max,n);writes++;if(listener!=null)listener.onProgressChanged(this,progress,false);}
    public void setOnSeekBarChangeListener(OnSeekBarChangeListener l){listener=l;}
}""",
mi+".HyperProgressSeekBar":"""
public class HyperProgressSeekBar extends android.widget.SeekBar {
    public OnSeekBarChangeListener mOnSeekBarChangeListener;
    public final int mProgressSeekBarMinHeight=Integer.parseInt("20");
    public final int mProgressSeekBarMaxHeight=Integer.parseInt("32");
    public int mProgressHeight=20;
}""",
vm+".SeekBarViewModel":"""
public class SeekBarViewModel {
    public static class SeekBarChangeListener implements android.widget.SeekBar.OnSeekBarChangeListener {
        public int userEvents;
        public void onProgressChanged(android.widget.SeekBar v,int n,boolean user){if(user) userEvents++;}
    }
}""",
pkg+".MiuiSeekBarRenderState":"""
public class MiuiSeekBarRenderState {
    public final boolean scrubbing;
    public MiuiSeekBarRenderState(boolean b){scrubbing=b;}
}""",
pkg+".MiuiMediaViewHolder":"""
import miuix.miuixbasewidget.widget.HyperProgressSeekBar;
public class MiuiMediaViewHolder {
    public HyperProgressSeekBar seekBar=new HyperProgressSeekBar();
    public android.widget.SeekBar replacement;
}""",
pkg+".MiuiMediaViewControllerImpl":"""
public class MiuiMediaViewControllerImpl {
    public MiuiMediaViewHolder holder;
    public boolean panelAnimating;
    public MiuiSeekBarRenderState seekBarRenderState;
    public void attach(MiuiMediaViewHolder h){holder=h;seekBarRenderState=null;}
    public void detach(){holder=null;seekBarRenderState=null;}
    public void onRenderState(MiuiSeekBarRenderState s){if(holder!=null&&!panelAnimating)seekBarRenderState=s;}
}""",
di+".MiuiIslandMediaViewHolder":"""
import miuix.miuixbasewidget.widget.HyperProgressSeekBar;
public class MiuiIslandMediaViewHolder {
    public final HyperProgressSeekBar seekBar=new HyperProgressSeekBar();
    public android.widget.SeekBar replacement;
}""",
di+".MiuiIslandMediaViewBinderImpl":"""
import com.android.systemui.statusbar.notification.mediacontrol.MiuiSeekBarRenderState;
public class MiuiIslandMediaViewBinderImpl {
    public MiuiIslandMediaViewHolder holder,dummyHolder;
    public MiuiSeekBarRenderState seekBarRenderState,dummySeekBarRenderState;
    public void attach(MiuiIslandMediaViewHolder h,MiuiIslandMediaViewHolder d){
        holder=h;dummyHolder=d;seekBarRenderState=dummySeekBarRenderState=null;
    }
    public void detach(){attach(null,null);}
    public void seekBarChanged(MiuiSeekBarRenderState s,MiuiIslandMediaViewHolder h,boolean dummy){
        if(h==null)return;
        if(dummy)dummySeekBarRenderState=s;else seekBarRenderState=s;
    }
    public void onRenderState(MiuiSeekBarRenderState s){
        seekBarChanged(s,holder,false);seekBarChanged(s,dummyHolder,true);
    }
}""",
app+".IslandTest":"""
import android.widget.SeekBar;
import com.android.systemui.media.controls.ui.viewmodel.SeekBarViewModel.SeekBarChangeListener;
import com.android.systemui.statusbar.notification.mediacontrol.*;
import com.android.systemui.statusbar.notification.mediaisland.*;
public class IslandTest {
    static int creates;
    static SeekBar resolve(Object h,boolean create){
        var role=(MiuiIslandMediaViewHolder)h;
        if(create && role.replacement==null){
            role.replacement=new SeekBar();
            role.seekBar.parent=null;
            role.replacement.parent=new Object();
            creates++;
        }
        return role.replacement;
    }
    static MiuiIslandMediaViewHolder sample(int start){
        var h=new MiuiIslandMediaViewHolder();
        h.seekBar.parent=new Object();
        h.seekBar.max=600000;h.seekBar.progress=start;
        h.seekBar.mOnSeekBarChangeListener=new SeekBarChangeListener();
        return h;
    }
    public static void main(String[] args){
        var c=new MiuiIslandMediaViewBinderImpl();
        var heights=MediaTrackHeight.probeIsland(c.getClass());
        assert heights!=null && heights.length==2 && heights[0].attach.equals(heights[1].attach);
        assert heights[0].attach.getParameterCount()==2;
        assert MediaTrackHeight.probeIsland(null)==null && MediaTrackHeight.probeIsland(MiuiMediaViewControllerImpl.class)==null;
        assert MediaTrackHeight.probe(c.getClass())==null;
        for (int dpi : new int[]{240,320,420,480,523,560,640}) {
            for (int dp=2; dp<=14; ++dp) {
                int px=MediaTrackHeight.islandPixels(dp,dpi/160f);
                assert px>=2 && px%2==0 && Math.abs(px-dp*dpi/160f)<=1.51f;
            }
        }
        assert MediaTrackHeight.islandPixels(1,3)==18 && MediaTrackHeight.islandPixels(15,3)==18;
        var live=sample(231000);
        var transition=sample(12000);
        c.attach(live,transition);
        assert !heights[0].apply(c,transition,11) && !heights[1].apply(c,live,11);
        assert heights[0].apply(c,live,11) && heights[1].apply(c,transition,11);
        for (var bar:new SeekBar[]{live.seekBar,transition.seekBar}) {
            assert bar.getMinHeight()==36 && bar.getMaxHeight()==36 && bar.invalidations==1 && bar.writes==0;
        }
        assert live.seekBar.mProgressHeight==36 && transition.seekBar.mProgressHeight==36;
        assert live.seekBar.progress==231000 && transition.seekBar.progress==12000;
        assert heights[0].apply(c,live,11) && live.seekBar.invalidations==1;
        live.seekBar.pressed=true;
        assert !heights[0].apply(c,live,2) && live.seekBar.mProgressHeight==36;
        live.seekBar.pressed=false;
        live.seekBar.fail=true;
        assert !heights[0].apply(c,live,2) && live.seekBar.mProgressHeight==36 && live.seekBar.getMaxHeight()==36;
        c.attach(live,null);
        assert !heights[1].apply(c,transition,6) && !heights[1].apply(c,null,6);
        live.seekBar.fail=false;
        assert heights[0].apply(c,live,6) && live.seekBar.mProgressHeight==20;
        c.detach();
        assert !heights[0].apply(c,live,6);
        System.out.println("PASS island track height, dual roles, slider density, rollback, detach and stale guard");
        var main=sample(275000);
        var dummy=sample(23000);
        var s=new MiuiSeekBarRenderState(false);
        var d=new MiuiSeekBarRenderState(true);
        var slots=MediaRenderBridge.probeIsland(c.getClass(),IslandTest::resolve);
        assert slots!=null && slots.length==2;
        assert slots[0].render.getName().equals("onRenderState") && slots[1].attach.getParameterCount()==2;
        assert MediaRenderBridge.probeIsland(MiuiMediaViewControllerImpl.class,IslandTest::resolve)==null;
        assert MediaRenderBridge.probe(c.getClass(),IslandTest::resolve)==null;
        c.attach(main,dummy);
        slots[0].attached(c,dummy);slots[1].attached(c,main);
        assert creates==0;
        slots[0].attached(c,main);slots[1].attached(c,dummy);
        var a=main.replacement;var b=dummy.replacement;
        assert creates==2 && a!=b && a.listener!=b.listener;
        assert a.listener==main.seekBar.mOnSeekBarChangeListener && b.listener==dummy.seekBar.mOnSeekBarChangeListener;
        assert a.progress==275000 && b.progress==23000;
        main.seekBar.progress=300000;dummy.seekBar.progress=100000;
        c.seekBarChanged(s,main,false);
        for(var slot:slots)slot.rendered(c,s);
        assert a.progress==300000 && b.progress==23000;
        c.onRenderState(s);for(var slot:slots)slot.rendered(c,s);
        assert b.progress==100000;
        main.seekBar.progress=310000;dummy.seekBar.progress=110000;
        c.onRenderState(d);for(var slot:slots)slot.rendered(c,d);
        assert a.progress==300000 && b.progress==100000;
        b.pressed=true;c.onRenderState(s);for(var slot:slots)slot.rendered(c,s);
        assert a.progress==310000 && b.progress==100000;
        b.pressed=false;dummy.seekBar.enabled=false;dummy.seekBar.progress=0;
        for(var slot:slots)slot.rendered(c,s);
        assert !b.enabled && b.progress==0 && a.enabled;
        assert ((SeekBarChangeListener)a.listener).userEvents==0;
        for(var slot:slots)slot.detaching(c);c.detach();
        assert a.listener==null && b.listener==null;
        var next=sample(123);
        c.attach(next,null);
        slots[0].attached(c,next);slots[1].attached(c,null);c.onRenderState(s);
        for(var slot:slots)slot.rendered(c,s);
        assert creates==3 && next.replacement.progress==123 && a.progress==310000;
        for(var slot:slots)slot.detaching(c);c.detach();
        c.attach(next,dummy);dummy.seekBar.mOnSeekBarChangeListener=null;
        slots[0].attached(c,next);slots[1].attached(c,dummy);
        assert creates==3 && next.replacement.listener!=null && b.listener==null;
        System.out.println("PASS OS4 island main/dummy, independent commits, no drag overwrite, absent dummy, teardown, rebuild");
    }
}""",

app+".BridgeTest":"""
import android.widget.SeekBar;
import android.os.Looper;
import com.android.systemui.media.controls.ui.viewmodel.SeekBarViewModel.SeekBarChangeListener;
import com.android.systemui.statusbar.notification.mediacontrol.*;
public class BridgeTest {
    static int create;
    static SeekBar resolve(Object h,boolean make){
        var holder=(MiuiMediaViewHolder)h;
        if (make && holder.replacement==null) {
            holder.replacement=new SeekBar();
            holder.replacement.parent=new Object();
            holder.seekBar.parent=null;
            create++;
        }
        return holder.replacement;
    }
    public static void main(String[] args){
        var c=new MiuiMediaViewControllerImpl();
        var h=new MiuiMediaViewHolder();
        var s=new MiuiSeekBarRenderState(false);
        var drag=new MiuiSeekBarRenderState(true);
        var nativeBar=h.seekBar;
        nativeBar.parent=new Object();nativeBar.visibility=8;
        nativeBar.max=600000;nativeBar.progress=350000;
        assert MediaTrackHeight.probe(String.class)==null && MediaTrackHeight.probe(null)==null;
        var height=MediaTrackHeight.probe(c.getClass());
        assert height!=null && height.attach.getName().equals("attach");
        assert MediaTrackHeight.pixels(80,523f/160)==26;
        assert MediaTrackHeight.pixels(20,3)==6 && MediaTrackHeight.pixels(110,4)==44;
        assert MediaTrackHeight.pixels(19,3)==24 && MediaTrackHeight.pixels(111,3)==24;
        for(int dpi:new int[]{240,320,420,480,523,560,640}){
            int previous=0;
            for(int tenths=20;tenths<=110;++tenths){
                int px=MediaTrackHeight.pixels(tenths,dpi/160f);
                assert px>=previous && px%2==0 && px>=2 && Math.abs(px-tenths*dpi/1600f)<=1.51f;
                previous=px;
            }
        }
        var nativeHolder=new MiuiMediaViewHolder();
        var track=nativeHolder.seekBar;
        assert !height.apply(c,nativeHolder,80);
        c.attach(nativeHolder);
        assert !height.apply(c,h,80);
        Looper.mine=null;assert !height.apply(c,nativeHolder,80);Looper.mine=Looper.MAIN;
        track.pressed=true;assert !height.apply(c,nativeHolder,80);track.pressed=false;
        track.mProgressHeight=30;assert !height.apply(c,nativeHolder,80);track.mProgressHeight=20;
        track.fail=true;assert !height.apply(c,nativeHolder,110);track.fail=false;
        assert track.getMinHeight()==20 && track.getMaxHeight()==20;
        assert track.mProgressHeight==20 && track.mProgressSeekBarMinHeight==20 && track.mProgressSeekBarMaxHeight==32;
        assert height.apply(c,nativeHolder,80) && height.apply(c,nativeHolder,80);
        assert track.getMinHeight()==26 && track.getMaxHeight()==26;
        assert track.mProgressHeight==26 && track.mProgressSeekBarMinHeight==26 && track.mProgressSeekBarMaxHeight==32;
        assert track.invalidations==1 && track.writes==0 && track.listener==null;
        track.setMaxHeight(20);
        assert height.apply(c,nativeHolder,80) && track.getMaxHeight()==26 && track.invalidations==2;
        var newHolder=new MiuiMediaViewHolder();
        c.attach(newHolder);
        assert !height.apply(c,nativeHolder,80);
        assert height.apply(c,newHolder,110);
        assert newHolder.seekBar.mProgressHeight==36 && newHolder.seekBar.mProgressSeekBarMaxHeight==36;
        c.detach();assert !height.apply(c,newHolder,80);
        System.out.println("PASS native track shader and primary bounds, density, attach, stale, press, rollback, repeat, maximum");
        var b=MediaRenderBridge.probe(c.getClass(),BridgeTest::resolve);
        assert b!=null && MediaRenderBridge.probe(String.class,BridgeTest::resolve)==null;
        c.attach(h);b.attached(c,h);assert create==0;
        nativeBar.mOnSeekBarChangeListener=(v,n,u)->{};
        b.attached(c,h);assert create==0;
        var cb=new SeekBarChangeListener();
        nativeBar.mOnSeekBarChangeListener=cb;
        Looper.mine=null;b.attached(c,h);assert create==0;
        Looper.mine=Looper.MAIN;b.attached(c,new MiuiMediaViewHolder());assert create==0;
        b.attached(c,h);var to=h.replacement;
        assert to.visibility==8 && to.listener==cb && to.max==600000 && to.progress==350000;
        int writes=to.writes;
        b.attached(c,h);assert create==1 && to.writes==writes;
        nativeBar.progress=400000;c.panelAnimating=true;c.onRenderState(s);b.rendered(c,s);
        assert to.writes==writes;
        c.panelAnimating=false;c.onRenderState(s);b.rendered(c,drag);assert to.writes==writes;
        b.rendered(c,s);assert to.progress==400000;
        nativeBar.progress=450000;c.onRenderState(drag);b.rendered(c,drag);assert to.progress==400000;
        to.pressed=true;c.onRenderState(s);b.rendered(c,s);assert to.progress==400000;
        to.pressed=false;b.rendered(c,s);assert to.progress==450000;
        nativeBar.enabled=false;nativeBar.progress=0;b.rendered(c,s);
        assert !to.enabled && to.progress==0 && cb.userEvents==0;
        to.listener.onProgressChanged(to,5000,true);assert cb.userEvents==1;
        b.detaching(c);c.detach();assert to.listener==null;
        b.rendered(c,s);b.detaching(c);assert create==1;
        var h2=new MiuiMediaViewHolder();h2.seekBar.mOnSeekBarChangeListener=cb;
        c.attach(h2);b.attached(c,h2);assert create==2 && h2.replacement.listener==cb;
        h2.seekBar.progress=77;h2.replacement.parent=null;c.onRenderState(s);b.rendered(c,s);
        assert h2.replacement.progress==0 && to.progress==0;
        System.out.println("PASS current holder, native-listener identity, lifecycle, disabled, drag, stale, detached, repeat, rebuild");
    }
}"""
}
with tempfile.TemporaryDirectory() as tmp:
    files=[str(plugin/'MediaRenderBridge.java'), str(plugin/'MediaTrackHeight.java')]
    for fqcn,body in source.items():
        package,_,name=fqcn.rpartition('.')
        path=Path(tmp)/(name+'.java')
        path.write_text('package '+package+';\n'+body)
        files.append(str(path))
    subprocess.run(['javac','-J-XX:-UsePerfData','-J-Djava.io.tmpdir='+tmp,'--release','17','-d',tmp,*files],check=True)
    subprocess.run(['java','-XX:-UsePerfData','-Djava.io.tmpdir='+tmp,'-ea','-cp',tmp,app+'.IslandTest'],check=True)
    subprocess.run(['java','-XX:-UsePerfData','-Djava.io.tmpdir='+tmp,'-ea','-cp',tmp,app+'.BridgeTest'],check=True)
