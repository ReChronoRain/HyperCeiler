#!/usr/bin/env python3
"""Run the real WifiIconOS4 hook callbacks against temporary host fixtures (JDK 21+)."""
# SPDX-License-Identifier: AGPL-3.0-or-later
from pathlib import Path
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
PACKAGE = 'com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all'
SRC = HERE.parents[1] / 'library/libhook/src/main/java' / PACKAGE.replace('.', '/') / 'WifiIconOS4.java'
BAR = 'com.android.systemui.statusbar.'
EZ = 'io.github.lingqiqi5211.ezhooktool.xposed.'
TYPES = {
    'android.view.ViewGroup': 'class ViewGroup {}',
    'android.util.Log': 'class Log { public static int d(String tag, String message) { return 0; } }',
    'com.sevtinge.hyperceiler.libhook.BuildConfig': 'class BuildConfig { public static final boolean DEBUG = true; }',
    BAR + 'views.MiuiStatusIconContainer': '''class MiuiStatusIconContainer extends ViewGroup {
        public final List<String> added = new ArrayList<>();
        public void addIgnoredSlots(List<String> slots) { added.addAll(slots); }
        public void setIgnoredSlots(List<String> slots) { throw new AssertionError("recursive reset"); }
    }''',
    BAR + 'pipeline.wifi.ui.viewmodel.LocationBasedWifiViewModel': 'class LocationBasedWifiViewModel {}',
    BAR + 'pipeline.wifi.ui.WifiUiAdapter': '''class WifiUiAdapter {
        public LocationBasedWifiViewModel bindGroup(ViewGroup group, StatusBarLocation location) {
            throw new AssertionError("do not replay the ROM binding");
        }
    }''',
    BAR + 'StatusIconDisplayable': 'interface StatusIconDisplayable {}',
    BAR + 'phone.StatusBarIconHolder': 'class StatusBarIconHolder {}',
    BAR + 'phone.StatusBarLocation': 'enum StatusBarLocation { HOME, KEYGUARD, QS_FAKE, QS, OTHER }',
    BAR + 'phone.ui.IconManager': '''class IconManager {
        public StatusBarLocation mLocation;
        public StatusIconDisplayable addHolder(int i, String slot, boolean blocked, StatusBarIconHolder h) {
            throw new AssertionError("do not replay the ROM method");
        }
    }''',
    BAR + 'pipeline.shared.ui.view.ModernStatusBarView': '''class ModernStatusBarView implements StatusIconDisplayable {
        public boolean isIconVisible() { return true; }
    }''',
    BAR + 'pipeline.wifi.ui.view.ModernStatusBarWifiView': 'class ModernStatusBarWifiView extends ModernStatusBarView {}',
    'com.sevtinge.hyperceiler.common.utils.PrefsBridge': '''class PrefsBridge {
        public static int mode;
        public static int getStringAsInt(String key, int fallback) {
            assert key.equals("system_ui_status_bar_icon_wifi") && fallback == 0;
            return mode;
        }
    }''',
    'io.github.libxposed.api.XposedInterface': 'interface XposedInterface { interface HookHandle { void unhook(); } }',
    EZ + 'java.IMethodHook': '''interface IMethodHook {
        default void before(HookParam p) {}
        default void after(HookParam p) {}
    }''',
    EZ + 'common.HookParam': '''class HookParam {
        public Object owner, result;
        public Object[] args;
        public Throwable error;
        public int writes;
        public Object getThisObject() { return owner; }
        public Object getResult() { return result; }
        public Object[] getArgs() { return args; }
        public Throwable getThrowable() { return error; }
        public void setResult(Object value) { writes++; result = value; }
    }''',
    'com.sevtinge.hyperceiler.libhook.base.BaseHook': '''abstract class BaseHook {
        public abstract void init();
        public static final Map<String, IMethodHook> hooks = new HashMap<>();
        public static int attempts, failAt, removed, errors;
        public static Class<?> findClassIfExists(String name) {
            try { return Class.forName(name); } catch (ClassNotFoundException e) { return null; }
        }
        public static HookHandle hookMethod(Method method, IMethodHook callback) {
            if (++attempts == failAt) return null;
            if (attempts == -failAt) throw new IllegalStateException("registration failed");
            String name = method.getName();
            if (hooks.put(name, callback) != null) throw new AssertionError("duplicate hook");
            return () -> {
                if (hooks.remove(name) != callback) throw new AssertionError("wrong callback");
                removed++;
            };
        }
        public static void debugCallbackError(String where, Throwable t) { errors++; }
    }''',
}

TEST = '''class WifiTest {
    static final IconManager manager = new IconManager();
    static void install(int mode, int failure) {
        hooks.clear();
        attempts = removed = errors = 0;
        failAt = failure;
        PrefsBridge.mode = mode;
        new WifiIconOS4().init();
    }

    static void add(Object owner, String slot, Object view, Throwable error) {
        HookParam p = new HookParam();
        p.owner = owner; p.result = view; p.error = error;
        p.args = new Object[]{0, slot, false, new StatusBarIconHolder()};
        hooks.get("addHolder").after(p);
        assert p.writes == 0 && p.result == view && p.error == error;
    }

    static void check(Object view, boolean rom, Throwable error, boolean expected) {
        HookParam p = new HookParam();
        p.owner = view; p.result = rom; p.error = error;
        hooks.get("isIconVisible").after(p);
        assert p.error == error && p.result.equals(expected);
        assert p.writes == (rom == expected ? 0 : 1) : "unexpected mutation";
    }

    static void bind(ViewGroup group, StatusBarLocation location, Throwable error) {
        HookParam p = new HookParam();
        p.owner = new WifiUiAdapter(); p.error = error;
        p.args = new Object[]{group, location};
        p.result = new LocationBasedWifiViewModel();
        hooks.get("bindGroup").after(p);
        assert p.writes == 0 && p.error == error;
    }

    static void reset(MiuiStatusIconContainer group, boolean hidden) {
        List<String> original = new ArrayList<>(List.of("alarm", "mobile"));
        HookParam p = new HookParam();
        p.owner = group; p.args = new Object[]{original};
        hooks.get("setIgnoredSlots").before(p);
        assert original.equals(List.of("alarm", "mobile"));
        assert p.writes == 0;
        if (hidden) {
            assert p.args[0] != original && p.args[0].equals(List.of("alarm", "mobile", "wifi"));
        } else {
            assert p.args[0] == original;
        }
        p.args[0] = List.of("wifi", "mobile");
        hooks.get("setIgnoredSlots").before(p);
        assert p.args[0].equals(List.of("wifi", "mobile"));
    }

    static void groups(Set<String> blocked, Throwable failure) {
        bind(new ViewGroup(), StatusBarLocation.HOME, null);
        for (StatusBarLocation location : StatusBarLocation.values()) {
            MiuiStatusIconContainer group = new MiuiStatusIconContainer();
            boolean hide = blocked.contains(location.name());
            reset(group, false);
            bind(group, location, failure);
            assert group.added.isEmpty();
            reset(group, false);
            bind(group, location, null);
            assert group.added.equals(hide ? List.of("wifi") : List.of());
            reset(group, hide);
            reset(new MiuiStatusIconContainer(), false);
            reset(group, hide);
            bind(group, StatusBarLocation.OTHER, null);
            reset(group, false);
        }
    }

    static void exercise(int mode, Set<String> blocked) {
        install(mode, 0);
        assert hooks.keySet().equals(Set.of("addHolder", "isIconVisible", "bindGroup", "setIgnoredSlots"));
        assert attempts == 4 && removed == 0;
        Throwable failure = new RuntimeException("ROM failed");
        ModernStatusBarWifiView wifi = new ModernStatusBarWifiView();
        for (StatusBarLocation location : StatusBarLocation.values()) {
            manager.mLocation = location;
            boolean hide = blocked.contains(location.name());
            for (String slot : new String[]{"wifi", "demo_wifi", "mobile", null}) {
                boolean hidden = hide && ("wifi".equals(slot) || "demo_wifi".equals(slot));
                add(manager, slot, wifi, null);
                check(wifi, true, null, !hidden);
                check(wifi, false, null, false);
                check(wifi, true, failure, true);
            }
        }
        manager.mLocation = mode == 12 ? StatusBarLocation.QS : StatusBarLocation.HOME;
        add(manager, "wifi", wifi, null);
        check(wifi, true, null, false);
        ModernStatusBarWifiView rebuilt = new ModernStatusBarWifiView();
        add(manager, "wifi", rebuilt, failure);
        check(rebuilt, true, null, true);
        add(manager, "wifi", rebuilt, null);
        check(rebuilt, true, null, false);
        manager.mLocation = StatusBarLocation.OTHER;
        add(manager, "wifi", wifi, null);
        check(wifi, true, null, true);
        check(rebuilt, true, null, false);
        manager.mLocation = null;
        add(manager, "wifi", rebuilt, null);
        check(rebuilt, true, null, true);
        ModernStatusBarView mobile = new ModernStatusBarView();
        manager.mLocation = StatusBarLocation.QS;
        add(manager, "wifi", mobile, null);
        check(mobile, true, null, true);
        add(manager, "wifi", null, null);
        groups(blocked, failure);
        assert errors == 0;
        add(new Object(), "wifi", wifi, null);
        assert errors == 1;
        check(wifi, true, null, true);
    }

    public static void main(String[] args) {
        for (int mode : new int[]{0, 1, -1, 13}) {
            install(mode, 0);
            assert attempts == 0 && hooks.isEmpty();
        }
        for (int failure : new int[]{1, -1, 2, -2}) {
            install(2, failure);
            assert hooks.isEmpty() && attempts == Math.abs(failure);
            assert removed == (attempts == 2 ? 1 : 0);
        }
        for (int failure : new int[]{3, -3, 4, -4}) {
            install(2, failure);
            assert hooks.keySet().equals(Set.of("addHolder", "isIconVisible"));
            assert removed == (Math.abs(failure) == 4 ? 1 : 0);
        }
        exercise(2, Set.of("HOME", "KEYGUARD", "QS_FAKE", "QS"));
        exercise(11, Set.of("HOME", "KEYGUARD", "QS_FAKE"));
        exercise(12, Set.of("QS"));
        System.out.println("PASS WifiIconOS4 and MiuiWifiGroups registration, ignored-list resets, region/slot policy, ROM errors, disabled and rebuilt views");
    }
}'''


def main():
    imports = f'''import java.util.*;
import java.lang.reflect.Method;
import android.view.ViewGroup;
import {BAR}views.MiuiStatusIconContainer;
import {BAR}pipeline.wifi.ui.WifiUiAdapter;
import {BAR}pipeline.wifi.ui.viewmodel.LocationBasedWifiViewModel;
import {BAR}StatusIconDisplayable;
import {BAR}phone.*;
import {BAR}phone.ui.IconManager;
import {BAR}pipeline.shared.ui.view.ModernStatusBarView;
import {BAR}pipeline.wifi.ui.view.ModernStatusBarWifiView;
import {EZ}common.HookParam;
import {EZ}java.IMethodHook;
import io.github.libxposed.api.XposedInterface.HookHandle;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import static com.sevtinge.hyperceiler.libhook.base.BaseHook.*;
'''
    with tempfile.TemporaryDirectory(prefix='wifi-icon-') as work:
        root = Path(work)
        for name, body in {**TYPES, PACKAGE + '.WifiTest': TEST}.items():
            package, simple = name.rsplit('.', 1)
            source = f'package {package};\n{imports}\npublic {body}\n'
            (root / (simple + '.java')).write_text(source, encoding='utf-8')
        subprocess.run(['javac', '--release', '21', '-encoding', 'UTF-8', '-d', root,
                        *root.glob('*.java'), SRC, SRC.with_name('MiuiWifiGroups.java')], check=True)
        subprocess.run(['java', '-ea', '-cp', root, PACKAGE + '.WifiTest'], check=True)


if __name__ == '__main__':
    main()
