// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.other;

import android.app.PendingIntent;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.AbstractList;
import java.util.List;

/** 仅供澎湃系统 4 的通知小窗显示判断使用。字段解析在注册时完成。 */
final class NotificationSlideScope {
    private final VarHandle settings;
    private final VarHandle localOnly;
    private final VarHandle packages;

    private NotificationSlideScope(VarHandle settings, VarHandle localOnly, VarHandle packages) {
        this.settings = settings;
        this.localOnly = localOnly;
        this.packages = packages;
    }

    static NotificationSlideScope bind(Class<?> host) {
        if (host == null) return null;
        try {
            Method check = host.getDeclaredMethod("canNotificationSlide", String.class, PendingIntent.class);
            if (check.getReturnType() != boolean.class || Modifier.isStatic(check.getModifiers())) return null;
            Class<?> type = host.getField("notificationSettingsManager").getType();
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            VarHandle active = lookup.findVarHandle(type, "mAllowNotificationSlide", List.class);
            // 只读字段或厂商移除了动态列表时保持原行为，不改写本地静态列表。
            if (!active.isAccessModeSupported(VarHandle.AccessMode.COMPARE_AND_SET)) return null;
            return new NotificationSlideScope(
                lookup.findVarHandle(host, "notificationSettingsManager", type),
                lookup.findVarHandle(type, "mDisableCloudData", boolean.class), active);
        } catch (ReflectiveOperationException | SecurityException | LinkageError ignored) {
            return null;
        }
    }

    Object enter(Object host, Object name, Object action) {
        if (!(name instanceof String pkg) || pkg.isEmpty() || !(action instanceof PendingIntent intent)
            || !intent.isActivity() || !pkg.equals(intent.getCreatorPackage())) return null;
        Object manager = settings.get(host);
        if (manager == null || (boolean) localOnly.get(manager)) return null;
        Object current = packages.getVolatile(manager);
        if (!(current instanceof List<?> original) || current instanceof SlideList) return null;
        SlideList view = new SlideList(manager, original, pkg);
        return packages.compareAndSet(manager, original, view) ? view : null;
    }

    void exit(Object token) {
        if (!(token instanceof SlideList view)) return;
        // 请求期间若系统推送了新列表，不能拿进入时的旧值覆盖它。
        view.active = false;
        packages.compareAndSet(view.manager, view, view.original);
    }

    private static final class SlideList extends AbstractList<Object> {
        private final Object manager;
        private final List<?> original;
        private final String target;
        private final Thread owner = Thread.currentThread();
        private boolean active = true;

        SlideList(Object manager, List<?> original, String target) {
            this.manager = manager;
            this.original = original;
            this.target = target;
        }

        @Override public boolean contains(Object value) {
            // 两版宿主都直接传入本次调用的包名对象。只在当前线程这一次匹配时生效。
            if (Thread.currentThread() == owner && active && value == target) {
                active = false;
                return true;
            }
            return original.contains(value);
        }

        @Override public Object get(int index) { return original.get(index); }
        @Override public int size() { return original.size(); }
    }
}
