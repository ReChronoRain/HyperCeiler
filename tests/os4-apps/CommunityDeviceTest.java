// SPDX-License-Identifier: AGPL-3.0-or-later
package community;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/** 仅用本地替身复现读取器缺失和非唯一，实际版本的命中情况需要另行实测。 */
public final class CommunityDeviceTest {
    private static final String[] FIELDS = {"DEVICE", "MODEL", "MANUFACTURER"};
    private static final String[] KEYS = {
        "ro.product.device", "ro.product.model", "ro.product.manufacturer", "ro.product.mod_device"
    };

    private static void configure(int fields, String empty) {
        PrefsBridge.values.clear();
        PrefsBridge.calls = 0;
        for (int i = 0; i < FIELDS.length; i++) {
            String setting = FIELDS[i].toLowerCase(java.util.Locale.ROOT);
            String value = (fields & (1 << i)) == 0 ? empty : "  示例" + i + "  ";
            PrefsBridge.values.put("community_device_modify_" + setting, value);
        }
    }

    private static void checkFields(DeviceModify hook, int selected, int readers) {
        for (int i = 0; i < FIELDS.length; i++) {
            boolean filled = (selected & (1 << i)) != 0;
            String expected = filled ? "示例" + i : "原值";
            assert hook.writes.getOrDefault(FIELDS[i], "原值").equals(expected);
            String want = (readers & (1 << i)) != 0 ? expected : "原值";
            assert hook.read(i, null).equals(want);
        }
    }

    private static void checkProperties(DeviceModify hook, int selected, int readers) {
        for (int i = 0; i < KEYS.length; i++) {
            int field = i % FIELDS.length;
            boolean use = (readers & 8) != 0 && (selected & (1 << field)) != 0;
            String expected = use ? "示例" + field : "原值";
            // 模拟应用使用属性后缀在运行时拼接，不依赖常量池中的同一实例。
            String suffix = i == FIELDS.length ? "mod_device" : FIELDS[i].toLowerCase(java.util.Locale.ROOT);
            String dynamicKey = String.join(".", "ro", "product", suffix);
            assert dynamicKey.equals(KEYS[i]);
            assert hook.read(3, KEYS[i]).equals(expected);
            assert hook.read(3, dynamicKey).equals(expected);
        }
        assert hook.read(3, null).equals("原值");
        assert hook.read(3, "ro.product.other").equals("原值");
    }

    private static void run(boolean enabled, int fields, int readers, String empty) {
        DeviceModify hook = new DeviceModify();
        hook.readers = readers;
        configure(fields, empty);
        if (enabled && (!hook.useDexKit() || hook.initDexKit())) hook.init();

        int selected = enabled ? fields : 0;
        int count = Integer.bitCount(selected);
        assert PrefsBridge.calls == (enabled ? 3 : 0);
        assert hook.queries == (selected == 0 ? 0 : 1 + count);
        assert hook.writes.size() == count;
        checkFields(hook, selected, readers);
        checkProperties(hook, selected, readers);
        int expectedHooks = Integer.bitCount(readers & selected);
        if (selected != 0 && (readers & 8) != 0) expectedHooks++;
        assert hook.hooks.size() == expectedHooks;
    }

    public static void main(String[] args) {
        int cases = 0;
        for (boolean enabled : new boolean[]{false, true}) {
            for (int fields = 0; fields < 8; fields++) {
                for (int readers = 0; readers < 16; readers++) {
                    for (String empty : new String[]{null, "", "  ", "　"}) {
                        run(enabled, fields, readers, empty);
                        cases++;
                    }
                }
            }
        }
        System.out.println("社区机型显示主机回归通过，组合数 " + cases);
    }
}

class Build {}

class PrefsBridge {
    static final Map<String, String> values = new HashMap<>();
    static int calls;
    static String getString(String key, String fallback) {
        calls++;
        return values.getOrDefault(key, fallback);
    }
}

class HookParam {
    Object argument;
    String result = "原值";
    Object[] getArgs() { return new Object[]{argument}; }
    void setResult(Object value) { result = (String) value; }
}

interface IMethodHook {
    void before(HookParam param);
}

class MethodMatcher {
    String source;
    static MethodMatcher create() { return new MethodMatcher(); }
    MethodMatcher declaredClass(String name) { source = name; return this; }
    MethodMatcher usingStrings(String text) { source = text; return this; }
    MethodMatcher paramCount(int count) { return this; }
    MethodMatcher returnType(Class<?> type) { return this; }
}

class FindMethod {
    MethodMatcher condition;
    static FindMethod create() { return new FindMethod(); }
    FindMethod matcher(MethodMatcher matcher) { condition = matcher; return this; }
    String singleOrNull() { return condition.source; }
}

abstract class BaseHook {
    private static final Map<String, Integer> SLOT = Map.of(
        "ro.product.mod_device", 0, "ro.product.model", 1, "ro.product.manufacturer", 2,
        "com.xiaomi.vipbase.utils.SystemProperties", 3
    );
    final Map<String, String> writes = new HashMap<>();
    final Map<Method, IMethodHook> hooks = new HashMap<>();
    int readers;
    int queries;
    protected abstract boolean useDexKit();
    protected abstract boolean initDexKit();
    public abstract void init();
    FindMethod findMethod(FindMethod query) { return query; }
    public String read0() { return "原值"; }
    public String read1() { return "原值"; }
    public String read2() { return "原值"; }
    public String read3(String key) { return "原值"; }

    private static Method method(int slot) {
        try {
            return slot == 3 ? BaseHook.class.getMethod("read3", String.class)
                : BaseHook.class.getMethod("read" + slot);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    Method optionalMember(String key, Function<BaseHook, String> query) {
        queries++;
        int slot = SLOT.get(query.apply(this));
        // 框架在零个候选和多个候选时都会给可选方法返回空值。
        return (readers & (1 << slot)) == 0 ? null : method(slot);
    }
    void setStaticObjectField(Class<?> owner, String field, Object value) {
        assert owner == Build.class;
        writes.put(field, (String) value);
    }
    void hookMethod(Method method, IMethodHook hook) {
        if (method == null || hooks.put(method, hook) != null) throw new AssertionError();
    }
    IMethodHook returnConstant(Object value) { return p -> p.setResult(value); }
    String read(int slot, String key) {
        HookParam p = new HookParam();
        p.argument = key;
        IMethodHook hook = hooks.get(method(slot));
        if (hook != null) hook.before(p);
        return p.result;
    }
}
