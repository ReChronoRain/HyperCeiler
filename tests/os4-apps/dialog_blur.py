#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Exercise the real MIUIX dialog entry gate and window callback without Android."""
from pathlib import Path
import subprocess
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / 'library/libhook/src/main/java'
BASE = 'com.sevtinge.hyperceiler.libhook.'
HOOK = 'io.github.lingqiqi5211.ezhooktool.xposed.'
STUBS = {
    'android.content.res.Configuration': 'public class Configuration {}',
    'android.view.Gravity': 'public class Gravity {public static final int CENTER=17, BOTTOM=80;}',
    'android.view.WindowManager': """
public interface WindowManager {
    class LayoutParams {
        public static final int FLAG_BLUR_BEHIND=4;
        public int radius=-1;
        public void setBlurBehindRadius(int value) {radius=value;}
    }
}
""",
    'android.view.Window': """
public class Window {
    public int flags=8;
    final WindowManager.LayoutParams params=new WindowManager.LayoutParams();
    public WindowManager.LayoutParams getAttributes(){return params;}
    public void addFlags(int flag){flags|=flag;}
}
""",
    'android.view.View': """
public class View {
    public Object getLayoutParams(){return null;}
    public void setLayoutParams(Object p){throw new AssertionError();}
}
""",
    'android.widget.FrameLayout': """
public class FrameLayout {
    public static class LayoutParams {
        public static final int MATCH_PARENT=-1;
        public int gravity, width, bottomMargin;
        public void setMarginStart(int m){}
        public void setMarginEnd(int m){}
    }
}
""",
    'com.hchen.database.HookBase': 'public @interface HookBase { String targetPackage(); }',
    'com.sevtinge.hyperceiler.common.log.XposedLog': """
public class XposedLog {public static void i(Object... args){} public static void e(Object... args){}}
""",
    'com.sevtinge.hyperceiler.common.utils.PrefsBridge': """
public class PrefsBridge {
    public static boolean blur;
    public static int gravity, radius;
    public static boolean getBoolean(String k){return k.equals("various_dialog_window_blur") && blur;}
    public static int getStringAsInt(String k,int d){return k.equals("various_dialog_gravity") ? gravity : d;}
    public static int getInt(String k,int d){return k.equals("various_dialog_window_blur_radius") ? radius : d;}
}
""",
    BASE+'rules.various.system.CollapseMiuiTitle': 'public class CollapseMiuiTitle {}',
    BASE+'rules.various.system.MiuiAppNoOverScroll': 'public class MiuiAppNoOverScroll {}',
    BASE+'utils.api.DisplayUtils': 'public class DisplayUtils {public static int dp2px(int dp){return dp*3;}}',
    BASE+'rules.various.dialog.DialogPanelBackground': """
class DialogPanelBackground {
    DialogPanelBackground(String key){}
    void bind(android.view.View v){}
}
""",
    BASE+'utils.hookapi.blur.BlurUtils': 'public class BlurUtils {public BlurUtils(Object... args){}}',
    HOOK+'common.HookParam': 'public record HookParam(Object getThisObject) {}',
    HOOK+'java.IMethodHook': """
public interface IMethodHook {
    void after(io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam p);
}
""",
    BASE+'base.BaseLoad': """
public abstract class BaseLoad {
    public abstract void onPackageLoaded();
    public static String pkg;
    protected String getPackageName(){return pkg;}
    public static boolean loaded;
    protected void initHook(Object hook,boolean enabled){
        if(enabled && hook instanceof BaseHook h){ loaded=true; h.init(); }
    }
}
""",
    BASE+'base.BaseHook': """
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
public abstract class BaseHook {
    protected final String TAG="test";
    public static class Controller {public Object mWindow=new android.view.Window();}
    public static boolean missing;
    public static IMethodHook constructor;
    public static int panels;
    public abstract void init();
    protected String getPackageName(){return BaseLoad.pkg;}
    protected Class<?> findClassIfExists(String name){return missing ? null : Controller.class;}
    protected java.lang.reflect.Field findFieldIfExists(Class<?> c,String name){
        try{return c.getField(name);}catch(NoSuchFieldException e){return null;}
    }
    protected Object getObjectField(Object obj,String name){throw new IllegalArgumentException();}
    protected void hookAllConstructors(Class<?> c, IMethodHook hook){constructor=hook;}
    protected void findAndHookMethod(Object... args){panels++;}
    protected void hookAllMethods(Object... args){panels++;}
}
""",
    BASE+'base.DialogTest': """
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.app.Others.VariousSystemApps;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public class DialogTest {
    public static void main(String[] args){
        for(String pkg:new String[]{"com.android.settings","com.miui.home","unrelated.app"})
        for(boolean missing:new boolean[]{true,false})
        for(int gravity=0;gravity<=2;gravity++)
        for(boolean blur:new boolean[]{true,false})
        for(int radius:new int[]{-1,0,30,120,300,301}){
            PrefsBridge.blur=blur;
            PrefsBridge.gravity=gravity;
            PrefsBridge.radius=radius;
            BaseLoad.pkg=pkg;
            BaseLoad.loaded=false;
            BaseHook.constructor=null;
            BaseHook.panels=0;
            BaseHook.missing=missing;
            new VariousSystemApps().onPackageLoaded();
            boolean eligible=!pkg.equals("unrelated.app");
            assert BaseLoad.loaded==(eligible && (blur || gravity!=0));
            assert (BaseHook.panels>0)==(eligible && !missing && gravity!=0);
            assert (BaseHook.constructor!=null)==(eligible && !missing && blur);
            if(BaseHook.constructor!=null){
                var host=new BaseHook.Controller();
                var window=(android.view.Window)host.mWindow;
                BaseHook.constructor.after(new HookParam(host));
                assert window.flags==12 && window.getAttributes().radius==Math.min(300,Math.max(0,radius));
                host.mWindow="incompatible";
                BaseHook.constructor.after(new HookParam(host));
            }
        }
        System.out.println("PASS 216 dialog combinations, default gravity, pixel radius, module scope and fallback");
    }
}
""",
}


def main():
    xml = ET.parse(ROOT / 'library/core/src/main/res/xml/various_dialog.xml')
    units = {item.get('{http://schemas.android.com/apk/res/android}key'):
             item.get('{http://schemas.android.com/apk/res-auto}format') for item in xml.iter()}
    assert units['prefs_key_various_dialog_window_blur_radius'] == '%s px'
    for name in ['horizontal', 'bottom']:
        assert units['prefs_key_various_dialog_margin_' + name] == '%s dp'
    with tempfile.TemporaryDirectory() as tmp:
        sources = []
        for name, body in STUBS.items():
            package, _, cls = name.rpartition('.')
            file = Path(tmp) / (cls + '.java')
            file.write_text(f'package {package};\n{body}\n', encoding='utf8')
            sources.append(file)
        for name in ['app.Others.VariousSystemApps', 'rules.various.dialog.DialogCustom']:
            sources.append(JAVA / ((BASE + name).replace('.', '/') + '.java'))
        subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8', '-d', tmp, *sources], check=True)
        subprocess.run(['java', '-ea', '-cp', tmp, BASE + 'base.DialogTest'], check=True)


if __name__ == '__main__':
    main()
