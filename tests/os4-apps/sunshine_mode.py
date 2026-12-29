# SPDX-License-Identifier: AGPL-3.0-or-later
"""离线运行真实磁贴设置页的初始联动与切换回调。仅使用内存样本。"""
import argparse
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

HC = 'com.sevtinge.hyperceiler'
UI = HC + '.hooker.systemui'
FAN = 'fan.preference'
SYS = HC + '.libhook.utils'
SAMPLE = {
    'android.os.Handler': '''public class Handler {
        public Handler(Looper l) {}
        public void post(Runnable r) { throw new AssertionError(); }
    }''',
    'android.os.Looper': 'public class Looper {public static Looper getMainLooper(){return null;}}',
    'android.os.Build': 'public class Build {public static class VERSION {public static int SDK_INT=37;}}',
    'androidx.annotation.NonNull': 'public @interface NonNull {}',
    'androidx.preference.Preference': '''public class Preference {
        private boolean visible;
        public boolean isVisible(){return visible;}
        public void setVisible(boolean value){visible=value;}
        public interface OnPreferenceChangeListener {boolean onPreferenceChange(Preference p,Object value);}
        public OnPreferenceChangeListener listener;
        public void setOnPreferenceChangeListener(OnPreferenceChangeListener l){listener=l;}
    }''',
    'androidx.preference.SwitchPreference': 'public class SwitchPreference extends Preference {}',
    FAN + '.DropDownPreference': '''public class DropDownPreference extends androidx.preference.Preference {
        public String value;
        public String getValue(){return value;}
    }''',
    FAN + '.SeekBarPreferenceCompat': '''public class SeekBarPreferenceCompat extends androidx.preference.Preference {
        public int max;
        public void setMaxValue(int v){max=v;}
    }''',
    HC + '.core.R': 'public class R {public static class xml {public static int system_ui_control_center_tiles=1;}}',
    SYS + '.api.DeviceHelper': '''public class DeviceHelper {
        public static class System {
            public static String who;
            public static String getWhoAmI(){return who;}
            public static boolean isMoreHyperOSVersion(float v){return true;}
            public static boolean isHyperOSVersion(float v){return true;}
        }
    }''',
    SYS + '.api.TelephonyManager': '''public class TelephonyManager {
        public static TelephonyManager getDefault(){return new TelephonyManager();}
        public boolean isFiveGCapable(){return false;}
    }''',
    SYS + '.api.ThreadPoolManager': '''public class ThreadPoolManager {
        public static ThreadPoolManager getInstance(){throw new AssertionError();}
        public void submit(Runnable work){throw new AssertionError();}
    }''',
    SYS + '.hookapi.tool.AppsTool': 'public class AppsTool {public static void killApps(String name){throw new AssertionError();}}',
    HC + '.common.utils.ShellUtils': '''public class ShellUtils {
        public static String result;
        public static String rootExecCmd(String ignored){return result;}
    }''',
    HC + '.dashboard.DashboardFragment': '''import androidx.preference.*;
        import fan.preference.*;
        import java.util.*;
        public class DashboardFragment {
            private final Map<String, Preference> controls=new HashMap<>();
            public String stored;
            public int reads;
            public void initPrefs(){}
            public int getPreferenceScreenResId(){return 0;}
            public void setFuncHint(Preference p,int i){}
            public DashboardFragment getSharedPreferences(){return this;}
            public boolean getBoolean(String key,boolean def){return def;}
            public String getString(String key,String def){reads++;return stored==null?def:stored;}
            @SuppressWarnings("unchecked")
            public <T extends Preference>T findPreference(String key){
                return (T)controls.computeIfAbsent(key,k->{
                    if(k.endsWith("radius")||k.endsWith("brightness"))return new SeekBarPreferenceCompat();
                    if(k.contains("_5g_")||k.contains("_new_mode"))return new DropDownPreference();
                    return new SwitchPreference();
                });
            }
        }''',
    UI + '.SunshineProbe': '''import fan.preference.*;
        import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper;
        import com.sevtinge.hyperceiler.common.utils.ShellUtils;
        public class SunshineProbe {
            static int failed;
            static void check(String name, boolean ok){
                if(!ok){failed++;System.out.println("失败 "+name);}
            }
            static TileSettings page(String who,String limit,String value,String disk){
                DeviceHelper.System.who=who;ShellUtils.result=limit;
                TileSettings t=new TileSettings();
                t.stored=disk;
                DropDownPreference row=t.findPreference("prefs_key_system_control_center_sunshine_new_mode_high");
                row.value=value;
                t.initPrefs();
                return t;
            }
            static boolean slider(TileSettings t){return t.mSunshineModeHighBrightness.isVisible();}
            public static void main(String[] args){
                for(String[] data:new String[][]{{"shell","4095"},{"root","2048"},{"root","未知"}}){
                    TileSettings t=page(data[0],data[1],"3","3");
                    check("普通入口无孤立控件 "+data[0]+" "+data[1],
                            t.mSunshineMode.isVisible()&&!t.mSunshineModeHigh.isVisible()&&!slider(t));
                }
                TileSettings t=page("root","4000","3","0");
                check("以已加载控件为准",slider(t)&&t.reads==0);
                check("高级入口及上限",t.mSunshineModeHighBrightness.max==4000&&!t.mSunshineMode.isVisible()
                        &&t.mSunshineModeHigh.isVisible()&&t.mSunshineModeHigh.listener==t);
                for(String value:new String[]{"0","1","2","3","1","3"}){
                    check("切换 "+value,t.onPreferenceChange(t.mSunshineModeHigh,value)&&slider(t)==value.equals("3"));
                }
                ShellUtils.result="不可用";t.initPrefs();
                check("重绑不沿用旧上限",!t.mSunshineModeHigh.isVisible()&&!slider(t));
                t.onPreferenceChange(t.mSunshineModeHigh,"3");
                check("已隐藏的旧回调无效",!slider(t));
                try{
                    t=page("root","4000","错误值","错误值");
                    check("非法初值",!slider(t));
                    t.onPreferenceChange(t.mSunshineModeHigh,null);
                    check("空白回调",!slider(t));
                }catch(RuntimeException e){check("错误值不应使页面崩溃",false);}
                t=page("root","4000","2","2");
                t.onPreferenceChange(t.mRoundedRect,true);
                check("圆角独立",t.mRoundedRectRadius.isVisible()&&!slider(t));
                if(failed!=0)throw new AssertionError(failed);
                System.out.println("普通、高级、重绑与异常输入全部通过");
            }
        }''',
}


def run(target):
    with TemporaryDirectory() as tmp:
        classes = Path(tmp)
        files = []
        for name, text in SAMPLE.items():
            package, simple = name.rsplit('.', 1)
            f = classes / (simple + '.java')
            f.write_text('package ' + package + ';\n' + text, encoding='utf8')
            files.append(str(f))
        subprocess.run(['javac', '-encoding', 'UTF-8', '-d', tmp, *files, str(target)], check=True)
        return subprocess.run(['java', '-cp', tmp, UI + '.SunshineProbe']).returncode


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('file', nargs='?', type=Path,
                        default=Path(__file__).resolve().parents[2] /
                        'library/core/src/main/java/com/sevtinge/hyperceiler/hooker/systemui/TileSettings.java')
    raise SystemExit(run(parser.parse_args().file))
