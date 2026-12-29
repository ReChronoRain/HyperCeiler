#!/usr/bin/env python3
"""Compile and exercise the real StickyFloatingWindows against host WM fixtures on JDK 21+."""
# SPDX-License-Identifier: AGPL-3.0-or-later
from pathlib import Path
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
PACKAGE = 'com.sevtinge.hyperceiler.libhook.rules.systemframework.freeform'
SRC = HERE.parents[1] / 'library/libhook/src/main/java' / PACKAGE.replace('.', '/') / 'StickyFloatingWindows.java'
EZ = 'io.github.lingqiqi5211.ezhooktool.xposed.'
WM = 'com.android.server.wm.'
TYPES = {
    'android.content.ComponentName': '''String pkg;
        public ComponentName(String pkg) { this.pkg = pkg; }
        public String getPackageName() { return pkg; }
        public String flattenToShortString() { return pkg + "/.Main"; }''',
    'android.content.Intent': '''ComponentName name;
        public Intent(String pkg) { if (pkg != null) name = new ComponentName(pkg); }
        public ComponentName getComponent() { return name; }
        public Intent setPackage(String pkg) { return this; }
        public Intent putExtra(String key, String value) { return this; }''',
    'android.content.Context': '''public Object getContentResolver() { return null; }
        public Object getMainLooper() { return null; }
        public void sendBroadcast(Intent i) { throw new AssertionError("unexpected broadcast"); }''',
    'android.app.ActivityManager': 'public static class RunningTaskInfo {}',
    'android.app.ActivityOptions': '''public int mode, flags;
        public float scale;
        public Rect bounds;
        public static boolean rejectScale;
        public static ActivityOptions makeBasic() { return new ActivityOptions(); }
        public int getLaunchDisplayId() { return 0; }
        public int getLaunchWindowingMode() { return mode; }
        public int getMiuiConfigFlag() { return flags; }
        public Rect getLaunchBounds() { return bounds; }
        public void setLaunchBounds(Rect r) { bounds = r; }
        public void setLaunchWindowingMode(int n) { mode = n; }
        public void setMiuiConfigFlag(int n) { flags = n; }
        public ActivityOptions getActivityOptionsInjector() { return this; }
        public void setFreeformScale(float n) {
            if (rejectScale) throw new UnsupportedOperationException();
            scale = n;
        }
        public int toBundle() { return flags; }
        public static ActivityOptions fromBundle(int flags) {
            var copy = makeBasic(); copy.flags = flags; return copy;
        }''',
    'android.os.Build': 'public static class VERSION { public static final int SDK_INT = 37; }',
    'android.os.Handler': '''public Handler(Object looper) {}
        public void removeCallbacks(Runnable r) {}
        public void postDelayed(Runnable r, long delay) { r.run(); }''',
    'android.provider.Settings': '''public static class Global {
        static String stored;
        public static String getString(Object context, String key) { return stored; }
        public static boolean putString(Object context, String key, String data) { stored = data; return true; }
    }''',
    'android.util.Pair<F,S>': '''public F first; public S second;
        public Pair(F first, S second) { this.first = first; this.second = second; }''',
    'android.util.MiuiMultiWindowUtils': '''public static Rect getFreeformRect(Context c) {
        return Rect.unflattenFromString("10 20 400 600");
    }''',
    'android.util.MiuiMultiWindowAdapter': '''public static final List<String> restricted = new ArrayList<>();
        public static final List<String> START_FROM_FREEFORM_BLACK_LIST_ACTIVITY = new ArrayList<>();
        public static List<String> getFreeformBlackList() { return restricted; }''',
    'android.graphics.Rect': '''public int left, top, right, bottom;
        public Rect() {}
        public Rect(Rect r) { left = r.left; top = r.top; right = r.right; bottom = r.bottom; }
        public boolean isEmpty() { return left >= right || top >= bottom; }
        public String flattenToString() { return left + " " + top + " " + right + " " + bottom; }
        public static Rect unflattenFromString(String value) {
            String[] a = value.split(" ");
            if (a.length != 4) return null;
            var r = new Rect();
            r.left = Integer.parseInt(a[0]); r.top = Integer.parseInt(a[1]);
            r.right = Integer.parseInt(a[2]); r.bottom = Integer.parseInt(a[3]); return r;
        }''',
    'com.sevtinge.hyperceiler.common.utils.api.ProjectApi': 'public static String mAppModulePkg = "example";',
    'com.sevtinge.hyperceiler.common.log.XposedLog': 'public static void w(String t, String msg, Throwable e) {}',
    EZ + 'common.HookParam': '''public Object[] args; Object target; public boolean failure;
        public HookParam(Object target, Object...args) { this.target = target; this.args = args; }
        public boolean isSkipped() { return false; }
        public boolean getHasThrowable() { return failure; }
        public Object getThisObject() { return target; }
        public Object[] getArgs() { return args; }''',
    EZ + 'java.IMethodHook': 'public void before(HookParam p) {} public void after(HookParam p) {}',
    'com.sevtinge.hyperceiler.libhook.base.BaseHook': '''
        public static Map<String,IMethodHook> hooks = new HashMap<>();
        public static String TAG = "test", ACTION_PREFIX = "";
        public void init() {}
        public static void hookMethod(Method method, IMethodHook callback) {
            String name = method.getDeclaringClass().getSimpleName() + "." + method.getName();
            if (method.getName().startsWith("dispatch") && method.getParameterTypes()[1] == int.class) name += "#int";
            hooks.put(name, callback);
        }
        public static void run(String name, boolean before, HookParam p) {
            IMethodHook callback = Objects.requireNonNull(hooks.get(name), name);
            if (before) callback.before(p); else callback.after(p);
        }
        protected static Class<?> findClassIfExists(String key) {
            try { return Class.forName(key); } catch (ClassNotFoundException e) { return null; }
        }
        protected static Object callMethod(Object target, String name, Object...args) {
            return invoke(target.getClass(), target, name, args);
        }
        protected static Object callStaticMethod(Class<?> type, String name, Object...args) {
            return invoke(type, null, name, args);
        }
        static Object invoke(Class<?> type, Object target, String name, Object...args) {
            for (var method : type.getMethods()) {
                if (method.getName().equals(name) && method.getParameterCount() == args.length) {
                    try { return method.invoke(target, args); }
                    catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
                }
            }
            throw new IllegalArgumentException(name);
        }
        protected static Object getObjectField(Object target, String name) {
            try { return target.getClass().getField(name).get(target); }
            catch (Exception e) { throw new RuntimeException(e); }
        }
        protected static int getIntField(Object target, String name) { return (int) getObjectField(target, name); }
        protected static Object getStaticObjectField(Class<?> type, String name) {
            try { return type.getField(name).get(null); }
            catch (Exception e) { throw new RuntimeException(e); }
        }
        protected static void registerHotReloadCleanup(Runnable r) {}
        protected static <T> T getHotReloadRuntimeState(String key, Class<T> type) { return null; }
        protected static void putHotReloadRuntimeState(String key, Object value) {}''',
    WM + 'ActivityRecord': 'public Intent intent; public ActivityRecord(Intent value) { intent = value; }',
    WM + 'ActivityTaskManagerService': '''public Context mContext = new Context();
        public Object mGlobalLock = new Object();
        public void onSystemReady() {}''',
    WM + 'ActivityTaskSupervisor': '''public ActivityTaskManagerService mService;
        public RootWindowContainer mRootWindowContainer;
        public int startActivityFromRecents(int a, int b, int c, SafeActivityOptions safe) { return 0; }''',
    WM + 'RootWindowContainer': '''public ActivityTaskManagerService mService;
        public ActivityRecord top = new ActivityRecord(new Intent("com.miui.home"));
        public ActivityRecord getTopResumedActivity() { return top; }
        public Task anyTaskForId(int id, int mode) { return mode == 0 ? new Task() : null; }''',
    WM + 'Task': '''public Intent intent = new Intent("org.notes");
        public int mTaskId = 23, mode = 5;
        public int getWindowingMode() { return mode; }
        public Rect getBounds() { return Rect.unflattenFromString("1 2 301 602"); }''',
    WM + 'SafeActivityOptions': '''public final ActivityOptions mOriginalOptions;
        public ActivityOptions mCallerOptions;
        public final int mOriginalCallingPid, mOriginalCallingUid;
        public SafeActivityOptions(ActivityOptions original, int pid, int uid) {
            mOriginalOptions = original; mOriginalCallingPid = pid; mOriginalCallingUid = uid;
        }''',
    WM + 'MiuiFreeformServiceImpl': '''public ActivityOptions modifyLaunchActivityOptionIfNeed(
        RootWindowContainer root, ActivityOptions options, Intent intent) { return options; }''',
    WM + 'ActivityStarterInjector': '''public ActivityOptions modifyLaunchActivityOptionIfNeed(
        ActivityTaskManagerService service, Object unused, ActivityOptions options, Object a, Object b,
        Intent intent, Object d, ActivityRecord source) { return options; }''',
    WM + 'MiuiFreeFormManagerService': '''public MiuiFreeFormActivityStack stack = new MiuiFreeFormActivityStack();
        public MiuiFreeFormActivityStack getMiuiFreeFormActivityStack(int id) { return stack; }
        public void dispatchFreeFormStackModeChanged(int action, int id) {}
        public void dispatchFreeFormStackModeChanged(int action, MiuiFreeFormActivityStack stack) {}
        public void onActivityStackConfigurationChanged(Task task, int before, int after) {}''',
    WM + 'MiuiFreeFormActivityStack': '''public Task mTask = new Task();
        public float getFreeFormScale() { return 0.7f; }
        public String getStackPackageName() { return "org.notes"; }''',
}


def main():
    with tempfile.TemporaryDirectory() as work:
        tmp = Path(work)
        for name, body in TYPES.items():
            package, decl = name.rsplit('.', 1)
            path = tmp / (decl.split('<')[0] + '.java')
            source = f"""package {package};
import java.lang.reflect.Method;
import java.util.*;
import android.app.ActivityOptions;
import android.content.*;
import android.graphics.Rect;
import {EZ}java.IMethodHook;
import {EZ}common.HookParam;
public class {decl} {{
    {body}
}}
"""
            path.write_text(source, encoding='utf-8')
        subprocess.run(['javac', '--release', '21', '-encoding', 'UTF-8', '-d', tmp,
                        *tmp.glob('*.java'), SRC, HERE / 'StickyWindowTest.java'], check=True)
        subprocess.run(['java', '-cp', tmp, PACKAGE + '.StickyWindowTest'], check=True)


if __name__ == '__main__':
    main()
