# SPDX-License-Identifier: AGPL-3.0-or-later
"""Exercise FixTilesList.init and its actual hook callback on the host JVM."""
from pathlib import Path
import argparse
import subprocess
import tempfile
import xml.etree.ElementTree as ET

PACKAGE = 'com.sevtinge.hyperceiler.libhook'
JAVA = {
    'android.content.Context': 'public class Context {}',
    PACKAGE + '.R': '''public class R {
        public static class string {
            public static final int miui_quick_settings_tiles_stock = 1;
            public static final int miui_quick_settings_tiles_stock_pad = 2;
        }
    }''',
    PACKAGE + '.utils.api.DeviceHelper': '''public class DeviceHelper {
        public static class Miui {
            public static boolean pad;
            public static boolean isPad() { return pad; }
        }
    }''',
    PACKAGE + '.utils.hookapi.tool.AppsTool': '''public class AppsTool {
        public static String phone, tablet;
        public static AppsTool getModuleRes(android.content.Context c) { return new AppsTool(); }
        public String getString(int id) { return id == 1 ? phone : tablet; }
    }''',
    'io.github.lingqiqi5211.ezhooktool.xposed.EzXposed': '''public class EzXposed {
        public static android.content.Context getAppContextOrNull() { return null; }
    }''',
    PACKAGE + '.base.BaseHook': '''import java.lang.reflect.Method;
    public abstract class BaseHook {
        public static boolean installed = true;
        public static int fallback;
        public interface Call { Object proceed(); Object getThisObject(); }
        public interface Hook { Object run(Call invocation); }
        public Hook hook;
        public abstract void init();
        protected Class<?> findClassIfExists(String name) {
            if (!name.equals("com.android.systemui.qs.pipeline.domain.adapter.MiuiQSHostAdapter"))
                throw new AssertionError(name);
            return installed ? Host.class : null;
        }
        public static class Host { public String getStockTiles() { throw new AssertionError(); } }
        protected Method findMethodExactIfExists(Class<?> cls, String name, Class<?>[] args) {
            try { return cls.getMethod(name, args); }
            catch (ReflectiveOperationException e) { throw new AssertionError(e); }
        }
        protected Object chain(Method method, Hook body) { return hook = body; }
        protected Object callMethod(Object host, String name) {
            if (!name.equals("getUserContext")) throw new AssertionError(name);
            return new android.content.Context();
        }
        protected void setResReplacement(String p, String t, String k, int id) {
            if (!p.equals("com.android.systemui") || !t.equals("string")) throw new AssertionError();
            fallback |= id;
        }
    }''',
    'test.Probe': '''import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.tiles.FixTilesList;
    import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool;
    import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui;
    import com.sevtinge.hyperceiler.libhook.base.BaseHook;
    import java.util.*;
    public class Probe {
        static void check(boolean test) { if (!test) throw new AssertionError(); }
        static String read(FixTilesList f, Object host, String raw) {
            int[] calls = {0};
            String value = (String) f.hook.run(new BaseHook.Call() {
                public Object proceed() { calls[0]++; return raw; }
                public Object getThisObject() { return host; }
            });
            check(calls[0] == 1);
            return value;
        }
        static FixTilesList setup() { FixTilesList f = new FixTilesList(); f.init(); return f; }
        public static void main(String[] args) {
            Object host = new BaseHook.Host();
            AppsTool.phone = args[0]; AppsTool.tablet = args[1];
            String stock = "wifi,bt,screenrecordertile,milinkcast,misharetile,coolingfan,taplus_tile,custom_GMS,custom(pkg/.Tile)";
            for (boolean pad : new boolean[]{false, true}) {
                Miui.pad = pad;
                FixTilesList f = setup();
                check(read(f, null, stock).equals(stock));
                String actual = read(f, host, stock);
                if (!actual.startsWith(stock + ",")) throw new AssertionError("host order or specs lost: " + actual);
                String fixed = pad ? args[1] : args[0];
                var expected = new LinkedHashSet<>(List.of(stock.split(",")));
                expected.addAll(List.of(fixed.split(",")));
                check(actual.equals(String.join(",", expected)));
                check(read(f, host, actual).equals(actual));
                check(read(f, host, "other_injected," + stock).equals("other_injected," + actual));
            }
            Miui.pad = false;
            AppsTool.phone = " wifi, ,  bt ,wifi, ,dark, ";
            FixTilesList f = setup();
            check(read(f, host, null).equals("wifi,bt,dark"));
            check(read(f, host, "").equals("wifi,bt,dark"));
            check(read(f, host, "  bt ,bt, , taplus_tile,, ").equals("bt,taplus_tile,wifi,dark"));
            AppsTool.phone = "";
            check(read(setup(), host, stock).equals(stock));
            BaseHook.installed = false;
            check(setup().hook == null && BaseHook.fallback == 3);
            System.out.println("PASS phone + tablet resources, host first, injected specs, trim, dedupe, repeat, missing host/context");
        }
    }'''
}

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--root', type=Path, default=Path(__file__).resolve().parents[2])
    parser.add_argument('--file', type=Path)
    args = parser.parse_args()
    main_dir = args.root / 'library/libhook/src/main'
    target = args.file or main_dir / 'java/com/sevtinge/hyperceiler/libhook/rules/systemui/controlcenter/tiles/FixTilesList.java'
    strings = ET.parse(main_dir / 'res/values/strings.xml')
    values = [strings.findtext(f"./string[@name='miui_quick_settings_tiles_stock{s}']") for s in ('','_pad')]
    assert all(values)
    with tempfile.TemporaryDirectory() as temp:
        root = Path(temp)
        sources = []
        for name, code in JAVA.items():
            source = root / (name.replace('.', '/') + '.java')
            source.parent.mkdir(parents=True, exist_ok=True)
            source.write_text('package ' + name.rsplit('.', 1)[0] + ';\n' + code, encoding='utf8')
            sources.append(str(source))
        subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8', '-d', temp, *sources, str(target)], check=True)
        subprocess.run(['java', '-cp', temp, 'test.Probe', *values], check=True)

if __name__ == '__main__':
    main()
