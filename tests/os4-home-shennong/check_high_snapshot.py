# SPDX-License-Identifier: AGPL-3.0-or-later
"""直接联编正式桌面快照的档位判断与布尔写入语句，模拟旧版接收端。"""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
folder = root / "library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook/provider"
provider = (folder / "SharedPrefsProvider.java").read_text("utf-8")
layout = (folder / "HomeLayoutPrefsSnapshot.java").read_text("utf-8")
start = provider.index("    private static boolean alreadyHigh(")
helper = provider[start:provider.index("\n    }", start) + 6]
start = layout.index("boolean keepLevel =")
assign = layout[start:layout.index(";", layout.index("row.add(", start)) + 1]
assert "alreadyHigh(values));" in provider
assert "return cursorValues(snapshot, hapticProfile, false);" in layout

code = r'''
import java.util.*;
class Check {
    static class SystemProperties {
        static String level;
        static int reads;
        static String get(String key, String fallback) {
            assert key.equals("persist.sys.computilityV2.devicelevel");
            reads++;
            if (level == null) throw new NoSuchMethodError();
            if (level.equals("deny")) throw new SecurityException();
            return level;
        }
    }
    HELPER
    static int encode(String key, boolean flag, boolean alreadyHigh) {
        String[] spec = {"boolean", key};
        List<Integer> row = new ArrayList<>();
        ASSIGN
        return row.get(0);
    }
    public static void main(String[] args) {
        String key = "home_other_high_models";
        for (String level : new String[]{null,"deny","","1","2","3","4","5","03","30"}) {
            for (boolean enabled : new boolean[]{false,true}) {
                SystemProperties.reads = 0;
                SystemProperties.level = level;
                var raw = Map.of("prefs_key_" + key, enabled);
                boolean keep = alreadyHigh(raw);
                assert SystemProperties.reads == (enabled ? 1 : 0);
                int expect = enabled && !"3".equals(level) && !"4".equals(level) ? 1 : 0;
                assert encode(key, enabled, keep) == expect;
                assert encode("home_other_disable_prestart", true, keep) == 1;
                assert encode("allow_hook", false, keep) == 0;
                assert raw.get("prefs_key_" + key) == enabled;
            }
        }
        SystemProperties.reads = 0;
        assert !alreadyHigh(Map.of());
        assert !alreadyHigh(Map.of("prefs_key_" + key, "true"));
        assert SystemProperties.reads == 0;
    }
}
'''.replace("HELPER", helper).replace("ASSIGN", assign)

with tempfile.TemporaryDirectory() as tmp:
    source = Path(tmp) / "Check.java"
    source.write_text(code, encoding="utf-8")
    subprocess.run(["javac", "-encoding", "UTF-8", str(source)], check=True)
    subprocess.run(["java", "-ea", "-cp", tmp, "Check"], check=True)
print("桌面旧版模块高档保护、原配置、其他开关与缺省回退测试通过。")
