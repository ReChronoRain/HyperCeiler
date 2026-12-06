import com.sevtinge.hyperceiler.common.log.ModuleLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.app.Others.VariousThirdApps;
import com.sevtinge.hyperceiler.libhook.appbase.input.InputMethodDexHelper;
import com.sevtinge.hyperceiler.libhook.appbase.input.MiuiImeSupport;
import java.util.HashSet;
import java.util.List;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.base.BaseLoad;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import java.util.Set;

public class RecreationTest {
    // The stock manager resets this cache during onDestroy, then reuses its classloader.
    public static class Manager {
        static int sIsImeSupport = -1;
        static void onDestroy() { sIsImeSupport = -1; }
        static boolean isImeSupport() { sIsImeSupport = 0; return false; }
        static boolean addMiuiBottomView() { return sIsImeSupport == 1; }
    }
    public static class OlderManager {
        static int sIsImeSupport = 0;
        static void addMiuiBottomView() {}
    }
    public static class PredicateOnly {
        static boolean isImeSupport() { return false; }
    }
    static int checks;
    static void check(boolean value) { checks++; if (!value) throw new AssertionError("check " + checks); }
    static HookParam before(Class<?> owner, String name) {
        var param = new HookParam();
        BaseHook.hooks.get(owner.getName()+"."+name).before(param);
        return param;
    }
    static void route(String style, boolean selected) {
        BaseLoad.loaded.clear(); PrefsBridge.values.clear(); AppsTool.queries=0;
        if (style != null) PrefsBridge.values.put("various_unlock_ime_style", style);
        PrefsBridge.values.put("various_unlock_ime_apps", selected ? Set.of("test.ime") : Set.of());
        new VariousThirdApps().onPackageLoaded();
    }
    public static void main(String[] args) {
        MiuiImeSupport.install(Manager.class);
        check(Manager.addMiuiBottomView());
        for (int i=0;i<100;i++) {
            Manager.onDestroy();
            check(Boolean.TRUE.equals(before(Manager.class,"isImeSupport").result));
            before(Manager.class,"addMiuiBottomView");
            check(Manager.addMiuiBottomView());
        }
        check(ModuleLog.logs.stream().filter(s->s.contains("restored support")).count()==1);
        MiuiImeSupport.install(OlderManager.class);
        OlderManager.sIsImeSupport=-1;
        before(OlderManager.class,"addMiuiBottomView");
        check(OlderManager.sIsImeSupport==1);
        MiuiImeSupport.install(PredicateOnly.class);
        check(Boolean.TRUE.equals(before(PredicateOnly.class,"isImeSupport").result));
        BaseHook.cleanups.forEach(Runnable::run);
        check(Manager.sIsImeSupport==-1 && OlderManager.sIsImeSupport==0);
        route("1",true);
        check(BaseLoad.loaded.contains("UnlockIme") && AppsTool.queries==0);
        route("2",true);
        check(BaseLoad.loaded.contains("MiAospIme") && !BaseLoad.loaded.contains("UnlockIme") && AppsTool.queries==0);
        route("0",true);
        check(!BaseLoad.loaded.contains("UnlockIme") && !BaseLoad.loaded.contains("MiAospIme"));
        route("1",false);
        check(!BaseLoad.loaded.contains("InputMethodClassLoaderDispatcher"));
        route(null,true);
        PrefsBridge.values.put("various_unlock_ime",true);
        new VariousThirdApps().onPackageLoaded();
        check(BaseLoad.loaded.contains("UnlockIme"));
        // Sogou/Baidu clipboard hook must still install on cold start when system context is null
        BaseLoad.pkg = "com.sohu.inputmethod.sogou.xiaomi";
        BaseLoad.loaded.clear(); PrefsBridge.values.clear(); AppsTool.queries = 0;
        PrefsBridge.values.put("sogou_xiaomi_clipboard", true);
        new VariousThirdApps().onPackageLoaded();
        check(BaseLoad.loaded.contains("SoGouClipboard") && AppsTool.queries == 0);

        // Shared IME clipboard hook on an unknown 3rd-party IME still mounts dispatcher when IMM context is unavailable
        BaseLoad.pkg = "org.unknown.ime";
        BaseLoad.loaded.clear(); PrefsBridge.values.clear(); AppsTool.queries = 0;
        PrefsBridge.values.put("various_phrase_clipboardlist", true);
        new VariousThirdApps().onPackageLoaded();
        check(BaseLoad.loaded.contains("InputMethodClassLoaderDispatcher"));

        // Per-loader retry on same ClassLoader across multiple loadDex calls
        ClassLoader cl = RecreationTest.class.getClassLoader();
        Set<String> completed = new HashSet<>();
        int[] attempts = new int[]{0, 0};
        List<InputMethodDexHelper.Loader> loaders = List.of(
            InputMethodDexHelper.loader("FirstDexReady", loader -> { attempts[0]++; return true; }),
            InputMethodDexHelper.loader("SecondDexReady", loader -> { attempts[1]++; return attempts[1] >= 2; })
        );
        InputMethodDexHelper.dispatchLoaders("Test", "test.ime", cl, loaders, completed);
        check(attempts[0] == 1 && attempts[1] == 1 && completed.contains("FirstDexReady") && !completed.contains("SecondDexReady"));
        InputMethodDexHelper.dispatchLoaders("Test", "test.ime", cl, loaders, completed);
        check(attempts[0] == 1 && attempts[1] == 2 && completed.contains("SecondDexReady"));
        InputMethodDexHelper.dispatchLoaders("Test", "test.ime", cl, loaders, completed);
        check(attempts[0] == 1 && attempts[1] == 2);

        System.out.println("IME recreation: " + checks + " checks passed (100 service resets, inlined cache path, old predicate/field variants, cleanup, selected/sogou/shared cold-start routing, multi-dex per-loader retry)");
    }
}
