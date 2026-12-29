#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Compile production SystemUI callbacks with stateful host doubles. No notifications are sent."""
import argparse
from pathlib import Path
import subprocess
import tempfile

LIB = Path(__file__).resolve().parents[2] / 'library/libhook/src/main/java/com/sevtinge/hyperceiler/libhook'
PKG = 'com.sevtinge.hyperceiler.libhook'
API = 'io.github.lingqiqi5211.ezhooktool.xposed'

SOURCES = {
    'android.os.PowerManager': '''
public class PowerManager {
    public boolean on;
    public boolean isInteractive() { return on; }
}
''',
    'android.app.NotificationManager': '''
public class NotificationManager {
    public static final int INTERRUPTION_FILTER_PRIORITY = 2;
    public int filter;
    public int getCurrentInterruptionFilter() { return filter; }
}
''',
    'android.content.Context': '''
import android.os.PowerManager;
import android.app.NotificationManager;
public class Context {
    public static final String POWER_SERVICE = "power", NOTIFICATION_SERVICE = "notification";
    public PowerManager power = new PowerManager();
    public NotificationManager manager = new NotificationManager();
    public int calls;
    public <T> T getSystemService(Class<T> cls) {
        calls++;
        if (cls == PowerManager.class) return cls.cast(power);
        if (cls == NotificationManager.class) return cls.cast(manager);
        throw new AssertionError();
    }
    public Object getSystemService(String name) {
        if (POWER_SERVICE.equals(name)) return getSystemService(PowerManager.class);
        if (NOTIFICATION_SERVICE.equals(name)) return getSystemService(NotificationManager.class);
        throw new AssertionError();
    }
}
''',
    API+'.common.HookParam': '''
public class HookParam {
    public Object host;
    public int muted;
    public Object getThisObject() { return host; }
    public void setResult(Object v) { assert v == null; muted++; }
}
''',
    API+'.java.IMethodHook': '''
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
public abstract class IMethodHook { public abstract void before(HookParam p); }
''',
    PKG+'.base.BaseHook': '''
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import java.util.*;
public abstract class BaseHook {
    public abstract void init();
    public static final List<IMethodHook> active = new ArrayList<>();
    public static int reads;
    public static Object getObjectField(Object host, String key) {
        assert "mContext".equals(key);
        reads++;
        return host;
    }
    protected void hookAllMethods(String cls, String name, IMethodHook hook) {
        assert "com.android.systemui.statusbar.notification.policy.MiuiAlertManager".equals(cls);
        assert "buzzBeepBlink".equals(name);
        active.add(hook);
    }
}
''',
    'test.Verify': '''
import android.content.Context;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
public class Verify extends BaseHook {
    public void init() {}
    static final String BASE="com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.";
    static int invoke(Object host) {
        HookParam param = new HookParam();
        param.host = host;
        for (var action : active) action.before(param);
        return param.muted;
    }
    public static void main(String[] args) throws Exception {
        boolean old = args.length != 0;
        int n = 0;
        for (int mask = 0; mask <= 3; mask++) {
            active.clear();
            boolean mute = (mask & 1) != 0;
            boolean zen = (mask & 2) != 0;
            if (old) {
                if (mute) ((BaseHook) Class.forName(BASE+"MuteVisibleNotifications").getConstructor().newInstance()).init();
                if (zen) ((BaseHook) Class.forName(BASE+"ZenModeFix").getConstructor().newInstance()).init();
            } else {
                ((BaseHook) Class.forName(BASE+"NotificationAlertPolicy")
                        .getConstructor(boolean.class,boolean.class).newInstance(mute,zen)).init();
            }
            assert active.size() == (old ? Integer.bitCount(mask) : (mask==0 ? 0 : 1));
            reads = 0;
            Context a = new Context(), b = new Context();
            for (int i = 0; i < 1000; i++) {
                Context c = ((i/50)%2 == 0) ? a : b;
                c.power.on = i % 2 == 0;
                c.manager.filter = (i/2)%5;
                boolean expected = (mute && c.power.on) || (zen && c.manager.filter >= 2);
                int prior = c.calls;
                int actual = invoke(c);
                assert (actual != 0) == expected;
                if (!old) {
                    assert actual <= 1;
                    assert c.calls - prior == (mute ? 1 : 0) + (zen && !(mute && c.power.on) ? 1 : 0);
                }
                n++;
            }
            System.out.printf("mask=%d registered=%d reads=%d services=%d%n",mask,active.size(),reads,a.calls+b.calls);
            if (!old) {
                assert invoke(null)==0 && invoke(new Object())==0;
                a.power = null;
                a.manager.filter = 3;
                assert invoke(a) == (zen ? 1 : 0);
                a.manager = null;
                assert invoke(a)==0;
            }
        }
        System.out.println("PASS " + n + " alert decisions");
    }
}
''',
}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--legacy', type=Path, help='directory of original hooks for an optional comparison')
    old = parser.parse_args().legacy
    if old:
        production = [old/(n+'.java') for n in ('MuteVisibleNotifications', 'ZenModeFix')]
    else:
        production = [LIB/'rules/systemui/controlcenter/NotificationAlertPolicy.java']
        for name in ['SystemUIB', 'SystemUIV']:
            code = (LIB/'app/SystemUI'/(name+'.java')).read_text('utf8')
            assert code.count('new NotificationAlertPolicy(muteInteractive, respectZen)') == 1
            assert code.count('getBoolean("system_ui_control_center_mute_visible_notice")') == 1
            assert code.count('getBoolean("system_ui_control_center_zen_fix")') == 1
            assert 'new ZenModeFix(' not in code and 'new MuteVisibleNotifications(' not in code
    with tempfile.TemporaryDirectory() as tmp:
        d = Path(tmp)
        for package, body in SOURCES.items():
            owner, cls = package.rsplit('.', 1)
            (d/(cls+'.java')).write_text(f'package {owner};\n{body}', encoding='utf8')
        subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8', '-d', d, *d.glob('*.java'), *production], check=True)
        subprocess.run(['java', '-ea', '-cp', d, 'test.Verify', *(['old'] if old else [])], check=True)

if __name__ == '__main__':
    main()
