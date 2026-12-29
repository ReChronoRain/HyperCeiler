// SPDX-License-Identifier: AGPL-3.0-or-later
package org.hyperceiler.tests.voice;

import android.app.Instrumentation;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import dalvik.system.PathClassLoader;
import java.io.FileInputStream;
import java.lang.reflect.*;
import java.security.MessageDigest;
import java.util.*;

/** Android runtime check with both APKs, running as the unprivileged test UID.
 * Never starts either service or WeChat. Only the foreground package is simulated.
 */
public final class VoiceCheck extends Instrumentation {
    private static final String ASSISTANT = "com.miui.voiceassist";
    private static final String SERVICE = "com.xiaomi.voiceassist.ScreenTranslationService";
    private static final String VOICE_SHA256 = "64a1c6bd9bfd71c941168a598bac48e4fa6ccacc61d5d76e76c3382fb2d36f82";
    private static final String APP = "com.sevtinge.hyperceiler";
    private static final String WECHAT = "com.tencent.mm";
    private String expected;
    private String phase = "start";

    @Override public void onCreate(Bundle options) {
        super.onCreate(options);
        expected = options == null ? null : options.getString("hcSha256");
        start();
    }

    static void check(boolean ok) { if (!ok) throw new AssertionError(); }

    private ClassLoader verified(String name, String hash) throws Exception {
        PackageManager pm = getContext().getPackageManager();
        PackageInfo pkg = pm.getPackageInfo(name, 0);
        if (ASSISTANT.equals(name)) {
            check(pkg.getLongVersionCode() == 508002100L && "8.2.100.12415".equals(pkg.versionName));
        }
        String path = pkg.applicationInfo.sourceDir;
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[65536];
        try (FileInputStream file = new FileInputStream(path)) {
            for (int n; (n = file.read(buf)) != -1; ) sha.update(buf, 0, n);
        }
        check(java.util.HexFormat.of().formatHex(sha.digest()).equalsIgnoreCase(hash));
        return new PathClassLoader(path, getClass().getClassLoader());
    }

    private void probe() throws Exception {
        phase = "verify Xiaomi APK";
        ClassLoader xiaoai = verified(ASSISTANT, VOICE_SHA256);
        phase = "read actual service";
        Class<?> service = xiaoai.loadClass(SERVICE);
        Field field = service.getDeclaredField("O1");
        int mods = field.getModifiers();
        check(field.getType() == Set.class && Modifier.isPublic(mods) &&
                Modifier.isFinal(mods) && Modifier.isStatic(mods));
        Set<?> stock = (Set<?>) field.get(null);
        check(stock.equals(Collections.singleton(WECHAT)) &&
                stock.getClass() == Collections.singleton(WECHAT).getClass());
        phase = "resolve manual callbacks";
        Method gate = service.getDeclaredMethod("B0");
        check(gate.getReturnType() == boolean.class && !Modifier.isStatic(gate.getModifiers()));
        Method menu = service.getDeclaredMethod("n0", service, xiaoai.loadClass("zq1.h"));
        check(Modifier.isStatic(menu.getModifiers()) && menu.getReturnType() == void.class);
        service.getDeclaredMethod("onStartCommand", android.content.Intent.class, int.class, int.class);
        xiaoai.loadClass(SERVICE + "$d").getDeclaredMethod("onTransBtnClick", boolean.class);
        xiaoai.loadClass(SERVICE + "$d").getDeclaredMethod("onRetryBtnClick");
        xiaoai.loadClass(SERVICE + "$j").getDeclaredMethod("onSideTransBtnClick", boolean.class);
        phase = "verify HyperCeiler APK";
        ClassLoader hc = verified(APP, expected);
        phase = "evaluate packaged rule";
        Class<?> type = hc.loadClass(APP + ".libhook.rules.voiceassist.WeChatTranslationPolicy");
        Object policy = type.getDeclaredConstructor().newInstance();
        Class<?> fn = hc.loadClass("kotlin.jvm.functions.Function0");
        Method check = type.getMethod("check", Set.class, fn);
        Method action = type.getMethod("duringAction", boolean.class, fn);
        // Model only the operation of B0. The installed immutable Set and policy are real.
        Object gateForWx = Proxy.newProxyInstance(hc, new Class<?>[]{fn}, (p,m,a) -> stock.contains(WECHAT));
        Object eval = Proxy.newProxyInstance(hc, new Class<?>[]{fn}, (p,m,a) -> check.invoke(policy, stock, gateForWx));
        check(Boolean.TRUE.equals(check.invoke(policy, stock, gateForWx)));
        check(Boolean.TRUE.equals(action.invoke(policy, false, eval)));
        check(Boolean.FALSE.equals(action.invoke(policy, true, eval)));
        check(Boolean.TRUE.equals(check.invoke(policy, stock, gateForWx)));
        type.getMethod("retire").invoke(policy);
        check(Boolean.TRUE.equals(action.invoke(policy, true, eval)));
        check(field.get(null) == stock && stock.equals(Collections.singleton(WECHAT)));
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            probe();
            result.putString("stream", "PASS Android ART: both APKs verified, callbacks resolved, real O1, simulated WeChat foreground, blocked / automatic blocked / manual allowed / restored / retired, original Set intact\n");
            finish(-1, result);
        } catch (Throwable error) {
            result.putString("stream", "FAIL " + phase + " " + error.getClass().getSimpleName() + "\n");
            finish(0, result);
        }
    }
}
