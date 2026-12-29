#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Run the production MIUIX spring callbacks on a desktop JDK (17+)."""
from pathlib import Path
import subprocess
import tempfile

RULE = 'com.sevtinge.hyperceiler.libhook.rules.various.system.MiuiAppNoOverScroll'
BASE = 'com.sevtinge.hyperceiler.libhook.base'
HOOK = 'io.github.lingqiqi5211.ezhooktool.xposed'
SOURCES = {
    'android.view.View': """
public class View {
    public static final int OVER_SCROLL_NEVER = 2;
    public int mode;
    public void setOverScrollMode(int value) { mode = value; }
}
""",
    'com.sevtinge.hyperceiler.common.log.XposedLog': """
public class XposedLog {
    public static int errors;
    public static void e(String t, String m, Throwable error) { errors++; }
}
""",
    HOOK + '.common.HookParam': """
public record HookParam(Object target, Object[] args) {
    public Object getThisObject() { return target; }
    public Object[] getArgs() { return args; }
}
""",
    HOOK + '.java.IMethodHook': """
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public interface IMethodHook {
    default void before(HookParam p) {}
    default void after(HookParam p) {}
}
""",
    BASE + '.BaseHook': """
import java.lang.reflect.Method;
import java.util.*;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
public abstract class BaseHook {
    protected final String TAG = "spring";
    public abstract void init();
    public static Class<?> layout, list;
    public static boolean badConstructor;
    public static Map<Class<?>, IMethodHook> ctors = new HashMap<>(), setters = new HashMap<>();
    public static Class<?> findClassIfExists(String n) {
        return switch (n) {
            case "miuix.springback.view.SpringBackLayout" -> layout;
            case "androidx.recyclerview.widget.RemixRecyclerView" -> list;
            default -> throw new AssertionError(n);
        };
    }
    public static void hookAllConstructors(Class<?> t, IMethodHook hook) {
        if (t == layout && badConstructor) throw new IllegalArgumentException();
        if (ctors.put(t, hook) != null) throw new AssertionError();
    }
    public static void hookMethod(Method m, IMethodHook hook) {
        if (m.getParameterCount() != 1 || m.getParameterTypes()[0] != boolean.class ||
            setters.put(m.getDeclaringClass(), hook) != null) throw new AssertionError();
    }
}
""",
    'test.Check': """
import android.view.View;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.rules.various.system.MiuiAppNoOverScroll;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class Check extends BaseHook {
    public void init() {}
    static class Layout extends View {
        private boolean mSpringBackEnable = true;
        public void setSpringBackEnable(boolean on) { mSpringBackEnable = on; }
    }
    static class Modern extends View {
        private boolean mSpringEnabled = true;
        private boolean mSpringBackEnable = true;
        public void setSpringEnabled(boolean on) { mSpringEnabled = on; }
    }
    static class LegacyParent extends View { private boolean mSpringBackEnable = true; }
    static class Legacy extends LegacyParent {
        public void setSpringEnabled(boolean on) {}
    }
    static class Renamed extends View {
        public String mSpringEnabled = "kept";
        public static boolean mSpringBackEnable = true;
        public void setSpringEnabled(boolean on) {}
    }
    static class Incompatible extends View {
        private final boolean mSpringEnabled = true;
        public static void setSpringEnabled(boolean on) {}
    }
    static class ConstructorOnly extends View { private boolean mSpringBackEnable = true; }
    static class NotView { public void setSpringEnabled(boolean on) {} }
    static void check(boolean condition) { if (!condition) throw new AssertionError(); }
    static void setup(Class<?> l, Class<?> r) {
        layout = l;
        list = r;
        ctors.clear();
        setters.clear();
        new MiuiAppNoOverScroll().init();
    }
    static void created(View v) {
        ctors.get(v.getClass()).after(new HookParam(v, new Object[0]));
        check(v.mode == (list == v.getClass() ? View.OVER_SCROLL_NEVER : 0));
    }
    static boolean requested(View v, boolean on) {
        Object[] args = {on};
        setters.get(v.getClass()).before(new HookParam(v, args));
        check(Boolean.FALSE.equals(args[0]));
        return (boolean) args[0];
    }
    public static void main(String[] args) {
        setup(Layout.class, Modern.class);
        Layout a = new Layout();
        Modern b = new Modern();
        created(a);
        created(b);
        check(!a.mSpringBackEnable && !b.mSpringEnabled && b.mSpringBackEnable);
        for (boolean on : new boolean[]{true, false}) {
            a.mSpringBackEnable = b.mSpringEnabled = true;
            a.setSpringBackEnable(requested(a, on));
            b.setSpringEnabled(requested(b, on));
            check(!a.mSpringBackEnable && !b.mSpringEnabled && b.mSpringBackEnable);
        }
        setup(ConstructorOnly.class, Legacy.class);
        ConstructorOnly c = new ConstructorOnly();
        Legacy d = new Legacy();
        created(c);
        created(d);
        check(!c.mSpringBackEnable && !((LegacyParent)d).mSpringBackEnable);
        check(!setters.containsKey(ConstructorOnly.class));
        requested(d, true);
        setup(null, Renamed.class);
        Renamed e = new Renamed();
        created(e);
        requested(e, true);
        check(e.mSpringEnabled.equals("kept") && Renamed.mSpringBackEnable);
        setup(null, Incompatible.class);
        created(new Incompatible());
        check(setters.isEmpty());
        setup(null, NotView.class);
        check(setters.isEmpty() && ctors.isEmpty() && XposedLog.errors == 0);
        badConstructor = true;
        setup(Layout.class, Modern.class);
        check(XposedLog.errors == 1 && ctors.size() == 1 && setters.size() == 2);
        created(new Modern());
        requested(new Layout(), true);
        System.out.println("PASS MIUIX layout, current and legacy lists, missing members and independent callbacks");
    }
}
"""
}

if __name__ == '__main__':
    root = Path(__file__).resolve().parents[2]
    rule = root / 'library/libhook/src/main/java' / (RULE.replace('.', '/') + '.java')
    with tempfile.TemporaryDirectory() as out:
        files = [rule]
        for name, body in SOURCES.items():
            file = Path(out) / (name.replace('.', '/') + '.java')
            file.parent.mkdir(exist_ok=True, parents=True)
            file.write_text('package ' + name.rsplit('.', 1)[0] + ';\n' + body, encoding='utf8')
            files.append(file)
        subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8', '-d', out, *files], check=True)
        subprocess.run(['java', '-cp', out, 'test.Check'], check=True)
