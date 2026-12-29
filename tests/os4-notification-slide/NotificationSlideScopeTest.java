// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.other;

import android.app.PendingIntent;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class NotificationSlideScopeTest {
    private static final String PKG = "example.notification";
    private static final String FIRST = "example.original";
    private static final PendingIntent ACTIVITY = new PendingIntent(new String(PKG), true);

    public static final class Settings {
        public boolean mDisableCloudData;
        public List<String> mAllowNotificationSlide = List.of(FIRST);
        public final List<String> mAllowNotificationSlideLocal = List.of("example.local");
    }

    public static final class Host {
        public Settings notificationSettingsManager = new Settings();
        boolean sameTask;

        public boolean canNotificationSlide(String name, PendingIntent action) {
            Settings m = notificationSettingsManager;
            List<String> packages = m.mDisableCloudData
                ? m.mAllowNotificationSlideLocal : m.mAllowNotificationSlide;
            return packages.contains(name) && action.isActivity() && !sameTask;
        }
    }

    public static final class ReadOnly {
        public final List<String> mAllowNotificationSlide = List.of(FIRST);
        public boolean mDisableCloudData;
    }

    public static final class ReadOnlyHost {
        public final ReadOnly notificationSettingsManager = new ReadOnly();
        public boolean canNotificationSlide(String name, PendingIntent action) { return false; }
    }

    public static final class WrongHost {
        public final Settings notificationSettingsManager = new Settings();
        public static boolean canNotificationSlide(String name, PendingIntent action) { return false; }
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static void rejects(NotificationSlideScope scope) {
        check(NotificationSlideScope.bind(null) == null, "缺少宿主");
        check(NotificationSlideScope.bind(Object.class) == null, "缺少方法");
        check(NotificationSlideScope.bind(WrongHost.class) == null, "静态方法应被排除");
        check(NotificationSlideScope.bind(ReadOnlyHost.class) == null, "只读字段应被排除");
        Host h = new Host();
        Settings s = h.notificationSettingsManager;
        List<String> old = s.mAllowNotificationSlide;
        List<String> local = s.mAllowNotificationSlideLocal;
        Object[][] requests = {
            {null, ACTIVITY}, {"", ACTIVITY}, {1, ACTIVITY}, {PKG, null},
            {PKG, new Object()}, {PKG, new PendingIntent(PKG, false)},
            {PKG, new PendingIntent(null, true)}, {"example.other", ACTIVITY}
        };
        for (Object[] r : requests) {
            check(scope.enter(h, r[0], r[1]) == null, "不符合条件的请求");
            check(s.mAllowNotificationSlide == old, "错误请求修改了列表");
        }
        scope.exit(null);
        scope.exit(new Object());
        s.mDisableCloudData = true;
        check(scope.enter(h, PKG, ACTIVITY) == null, "禁用云数据");
        check(s.mAllowNotificationSlide == old && s.mAllowNotificationSlideLocal == local, "本地模式有写入");
        s.mDisableCloudData = false;
        s.mAllowNotificationSlide = null;
        check(scope.enter(h, PKG, ACTIVITY) == null, "空列表引用");
        h.notificationSettingsManager = null;
        check(scope.enter(h, PKG, ACTIVITY) == null, "管理器缺失");
    }

    private static void singleUse(NotificationSlideScope scope) {
        Host h = new Host();
        Settings s = h.notificationSettingsManager;
        List<String> old = s.mAllowNotificationSlide;
        for (boolean blocked : new boolean[]{false, true}) {
            h.sameTask = blocked;
            Object token = scope.enter(h, PKG, ACTIVITY);
            check(token != null, "有效请求未进入");
            try {
                List<String> active = s.mAllowNotificationSlide;
                check(active != old && active.size() == 1 && active.get(0).equals(FIRST), "列表投影");
                check(active.contains(FIRST) && !active.contains(new String(PKG)), "不应命中同值的其他对象");
                check(scope.enter(h, PKG, ACTIVITY) == null, "嵌套请求未拒绝");
                check(h.canNotificationSlide(PKG, ACTIVITY) == !blocked, "原生后续条件必须继续执行");
                check(!h.canNotificationSlide(PKG, ACTIVITY), "重复消费");
            } finally {
                scope.exit(token);
            }
            scope.exit(token);
            check(s.mAllowNotificationSlide == old && old.equals(List.of(FIRST)), "退出时未原样恢复");
        }
    }

    private static void failure(NotificationSlideScope scope) {
        Host h = new Host();
        Settings s = h.notificationSettingsManager;
        List<String> old = s.mAllowNotificationSlide;
        IllegalStateException thrown = new IllegalStateException("模拟宿主异常");
        Object token = scope.enter(h, PKG, ACTIVITY);
        check(token != null, "异常路径未进入");
        List<String> retained = s.mAllowNotificationSlide;
        try {
            try {
                throw thrown;
            } finally {
                scope.exit(token);
            }
        } catch (IllegalStateException error) {
            check(error == thrown, "改变了宿主异常");
        }
        check(!retained.contains(PKG), "异常退出后旧视图仍可放行");
        check(s.mAllowNotificationSlide == old, "异常后未恢复原对象");
        token = scope.enter(h, PKG, ACTIVITY);
        check(token != null, "无法重新进入");
        List<String> replacement = List.of("example.update");
        s.mAllowNotificationSlide = replacement;
        scope.exit(token);
        check(s.mAllowNotificationSlide == replacement, "退出覆盖了新列表");
    }

    private static void concurrent(NotificationSlideScope scope) throws Exception {
        Host h = new Host();
        Settings s = h.notificationSettingsManager;
        List<String> old = s.mAllowNotificationSlide;
        var workers = Executors.newFixedThreadPool(2);
        try {
            Object token = scope.enter(h, PKG, ACTIVITY);
            check(token != null, "持有者未进入");
            try {
                check(workers.submit(() -> !s.mAllowNotificationSlide.contains(PKG)
                    && scope.enter(h, PKG, ACTIVITY) == null).get(5, TimeUnit.SECONDS), "跨线程泄漏");
                check(h.canNotificationSlide(PKG, ACTIVITY), "其他线程消耗了本次机会");
            } finally {
                scope.exit(token);
            }
            // 两个线程都尝试进入后才可退出，不能仅依赖启动先后或休眠时间。
            CyclicBarrier start = new CyclicBarrier(2);
            CyclicBarrier entered = new CyclicBarrier(2);
            Callable<Boolean> attempt = () -> {
                start.await(5, TimeUnit.SECONDS);
                Object t = scope.enter(h, PKG, ACTIVITY);
                try {
                    entered.await(5, TimeUnit.SECONDS);
                    check(h.canNotificationSlide(PKG, ACTIVITY) == (t != null), "错误线程获得机会");
                    return t != null;
                } finally {
                    scope.exit(t);
                }
            };
            var a = workers.submit(attempt);
            var b = workers.submit(attempt);
            check(a.get(10, TimeUnit.SECONDS) ^ b.get(10, TimeUnit.SECONDS), "必须恰好一名持有者");
            check(s.mAllowNotificationSlide == old, "并发结束未恢复原对象");
        } finally {
            workers.shutdownNow();
        }
    }

    public static void main(String[] args) throws Exception {
        NotificationSlideScope scope = NotificationSlideScope.bind(Host.class);
        check(scope != null, "公开宿主未匹配");
        rejects(scope);
        singleUse(scope);
        failure(scope);
        concurrent(scope);
        System.out.println("通过。通知小窗规则已核对身份、异常、只读、并发、嵌套、单次消费及列表恢复。");
    }
}
