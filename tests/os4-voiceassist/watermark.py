# SPDX-License-Identifier: AGPL-3.0-or-later
"""用翻译绘制配置的最小替身检验实际注册和文字筛选，测试无需连接设备。"""
from pathlib import Path
from subprocess import run
from tempfile import TemporaryDirectory

ROOT = Path(__file__).resolve().parents[2] / "library/libhook/src/main/java"
LIB = "com.sevtinge.hyperceiler.libhook."
RULE = LIB + "rules.voiceassist.RemoveScreenTransWatermark"
DEX = "org.luckypray.dexkit."
HOOK = "io.github.lingqiqi5211.ezhooktool.xposed."

STUBS = {
    HOOK + "common.HookParam": """public record HookParam(Object[] getArgs) {}""",
    HOOK + "java.IMethodHook": """public interface IMethodHook {
        void before(io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam p);
    }""",
    DEX + "result.base.BaseData": "public class BaseData {}",
    DEX + "result.ClassData": "public class ClassData extends org.luckypray.dexkit.result.base.BaseData {}",
    DEX + "query.FindClass": """public class FindClass {
        public static FindClass create() { return new FindClass(); }
        public FindClass matcher(Object matcher) { return this; }
    }""",
    DEX + "query.matchers.ClassMatcher": """public class ClassMatcher {
        public static ClassMatcher create() { return new ClassMatcher(); }
        public ClassMatcher usingStrings(String value) { return this; }
    }""",
    DEX + "DexKitBridge": """public class DexKitBridge {
        public DexKitBridge findClass(Object request) { return this; }
        public org.luckypray.dexkit.result.ClassData singleOrNull() { return null; }
    }""",
    LIB + "utils.hookapi.dexkit.IDexKit": """public interface IDexKit {
        org.luckypray.dexkit.result.base.BaseData dexkit(org.luckypray.dexkit.DexKitBridge d)
            throws ReflectiveOperationException;
    }""",
    LIB + "base.BaseHook": """public abstract class BaseHook {
        protected boolean useDexKit() { return false; }
        protected boolean initDexKit() { return false; }
        public abstract void init();
        public Class<?> host;
        public Object[] registered;
        protected Class<?> optionalMember(String key, Object selector) { return host; }
        protected void findAndHookConstructor(Class<?> type, Object... args) {
            if (type != host || registered != null) throw new AssertionError();
            registered = args;
        }
    }""",
    LIB + "utils.api.ContextUtils": """public class ContextUtils {
        public static final int FLAG_CURRENT_APP = 1;
        public static android.content.Context app;
        public static android.content.Context getContextNoError(int flag) {
            if (flag != FLAG_CURRENT_APP) throw new AssertionError();
            return app;
        }
    }""",
    "android.content.Context": """public record Context(String getPackageName,
        android.content.res.Resources getResources) {}""",
    "android.content.res.Resources": """public class Resources {
        public static class NotFoundException extends RuntimeException {}
        public int lookups, id;
        public String label;
        public int getIdentifier(String name, String type, String pkg) {
            if (!name.equals("screen_translation_watermark_tips") || !type.equals("string")
                || !pkg.equals("com.miui.voiceassist")) throw new AssertionError();
            lookups++;
            return id;
        }
        public String getString(int id) {
            if (id != 91 || label == null) throw new NotFoundException();
            return label;
        }
    }""",
}

TEST = """
import android.content.Context;
import android.content.res.Resources;
import com.sevtinge.hyperceiler.libhook.utils.api.ContextUtils;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class CheckWatermark {
    static class Known {
        Known() {}
        Known(String text, float size) {}
        Known(int color, String text) {}
    }
    static class Ambiguous {
        Ambiguous(String text, float size) {}
        Ambiguous(String text, int color) {}
    }
    static RemoveScreenTransWatermark bind(Class<?> type) {
        var rule = new RemoveScreenTransWatermark();
        rule.host = type;
        rule.initDexKit();
        rule.init();
        return rule;
    }
    static void text(IMethodHook hook, Object input, Object expected) {
        Object[] values = {input, 40f};
        hook.before(new HookParam(values));
        assert java.util.Objects.equals(values[0], expected) && values[1].equals(40f);
    }
    public static void main(String[] args) {
        assert bind(null).registered == null;
        assert bind(Object.class).registered == null;
        assert bind(Ambiguous.class).registered == null;
        Object[] parts = bind(Known.class).registered;
        assert parts.length == 3 && parts[0] == String.class && parts[1] == float.class;
        IMethodHook hook = (IMethodHook) parts[2];
        String mark = "AI生成";
        Resources res = new Resources();
        text(hook, mark, mark);
        ContextUtils.app = new Context("other.application", res);
        text(hook, mark, mark);
        assert res.lookups == 0;
        ContextUtils.app = new Context("com.miui.voiceassist", res);
        text(hook, mark, mark);
        res.id = 91;
        text(hook, mark, mark);
        res.label = mark;
        text(hook, mark, " ");
        text(hook, "星期一", "星期一");
        text(hook, mark + "示例", mark + "示例");
        text(hook, 2, 2);
        text(hook, null, null);
        hook.before(new HookParam(new Object[0]));
        res.label = "AI 生成";
        text(hook, mark, mark);
        text(hook, res.label, " ");
        assert res.lookups == 2;
        System.out.println("通过。核对构造器唯一性、精确文字、资源缺失、语言切换和编号复用");
    }
}
"""


def main():
    cases = dict(STUBS)
    key = LIB + "rules.voiceassist.CheckWatermark"
    cases[key] = TEST
    with TemporaryDirectory() as d:
        folder = Path(d)
        sources = [ROOT / (RULE.replace(".", "/") + ".java")]
        for name, code in cases.items():
            package, _, simple = name.rpartition(".")
            path = folder / (simple + ".java")
            path.write_text(f"package {package};\n{code}", encoding="utf-8")
            sources.append(path)
        run(["javac", "--release", "17", "-encoding", "UTF-8", "-d", folder, *sources], check=True)
        run(["java", "-ea", "-cp", folder, key], check=True)


if __name__ == "__main__":
    main()
