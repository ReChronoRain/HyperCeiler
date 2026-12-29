# SPDX-License-Identifier: AGPL-3.0-or-later
"""Test QSColor preference reads on both plugin paths with a local Android SDK jar."""
from pathlib import Path
import os
import subprocess
import sys
import tempfile

source = Path(__file__).resolve().parents[2] / "library/libhook/src/main/java"
hook = "com.sevtinge.hyperceiler.libhook"
plugin = hook + ".rules.systemui.plugin.systemui"
api = "io.github.lingqiqi5211.ezhooktool.xposed"
prefs = "com.sevtinge.hyperceiler.common.utils.PrefsBridge"
sdk = Path(os.getenv("ANDROID_HOME", "."))
android = Path(sys.argv[1]) if len(sys.argv) > 1 else sdk / "platforms/android-37.0/android.jar"


def check(root):
    def put(name, code):
        package, cls = name.rsplit(".", 1)
        (root / (cls + ".java")).write_text("package " + package + ";\n" + code, encoding="utf8")

    put(prefs, """
public class PrefsBridge {
    public static int mask, reads;
    public static boolean getBoolean(String key) {
        reads++;
        return (mask & switch(key) {
            case "system_ui_control_center_qs_open_color" -> 1;
            case "system_ui_control_center_qs_big_open_color" -> 2;
            default -> throw new AssertionError(key);
        }) != 0;
    }
    public static int getInt(String key, int def) {
        reads++;
        assert def == -1;
        return switch(key) {
            case "system_ui_control_center_qs_bg_color" -> 11;
            case "system_ui_control_center_qs_color" -> 12;
            case "system_ui_control_center_qs_big_bg_color" -> 21;
            case "system_ui_control_center_qs_big_color" -> 22;
            default -> throw new AssertionError(key);
        };
    }
}
""")
    put(api + ".common.HookParam", """
public class HookParam {
    public Object getThisObject(){return null;}
    public Object getResult(){return null;}
    public void setResult(Object v){}
    public Object[] getArgs(){return null;}
}
""")
    put(api + ".java.IMethodHook", "import " + api + """.common.HookParam;
public interface IMethodHook {
    default void before(HookParam p){}
    default void after(HookParam p){}
}
""")
    put("com.sevtinge.hyperceiler.common.log.XposedLog",
        "public class XposedLog { public static void w(String a,String b){} }")
    put(hook + ".base.BaseHook", """
public abstract class BaseHook {
    public abstract void init();
    public static int registrations;
    public static void findAndHookConstructor(Object... args){registrations++;}
    public static void findAndHookMethod(Object... args){registrations++;}
    public static void setObjectReplacement(Object... args){}
    public static void setObjectField(Object... args){}
    public static Object getObjectField(Object... args){return null;}
    public static Object callMethod(Object... args){return null;}
    public static int getIntField(Object... args){return 0;}
}
""")
    put(plugin + ".QSPluginColors", """
class QSPluginColors {
    static int routes;
    static boolean supported;
    static boolean installSmall(ClassLoader c, int bg, int fg) {
        assert bg == 11 && fg == 12;
        routes |= 1;
        return supported;
    }
    static boolean installCard(ClassLoader c, int bg, int fg) {
        assert bg == 21 && fg == 22;
        routes |= 2;
        return supported;
    }
}
""")
    put(plugin + ".Check", "import static " + prefs + ".*;\nimport " + hook + """.base.BaseHook;
public class Check {
    public static void main(String[] args) {
        for (boolean modern : new boolean[]{false,true}) {
            QSPluginColors.supported=modern;
            for (mask=0; mask<4; ++mask) {
                reads=0;
                QSPluginColors.routes=BaseHook.registrations=0;
                new QSColor().init();
                int sys=reads;
                assert BaseHook.registrations==(mask & 1);
                BaseHook.registrations=0;
                QSColor.pluginHook(Check.class.getClassLoader());
                assert QSPluginColors.routes==mask;
                assert (BaseHook.registrations>0)==(!modern && mask!=0);
                System.out.println("modern="+modern+" switches="+mask+" sys="+sys+" plugin="+(reads-sys));
                assert sys == 1+(mask & 1);
                assert reads-sys == 2 + 2*Integer.bitCount(mask);
            }
        }
    }
}
""")
    actual = source / plugin.replace(".", "/") / "QSColor.java"
    subprocess.run(["javac", "-encoding", "UTF-8", "--release", "17", "-cp", android,
                    "-d", root, actual, *root.glob("*.java")], check=True)
    subprocess.run(["java", "-ea", "-cp", os.pathsep.join([str(root), str(android)]),
                    plugin + ".Check"], check=True)


with tempfile.TemporaryDirectory() as tmp:
    check(Path(tmp))
