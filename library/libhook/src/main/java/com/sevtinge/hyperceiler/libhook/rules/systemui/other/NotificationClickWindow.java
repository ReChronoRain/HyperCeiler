/*
 * This file is part of HyperCeiler.

 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.

 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.

 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.

 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.systemui.other;

import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.SystemClock;
import android.view.Display;
import android.view.View;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedInterface;

/** OS4 手机通知点击小窗。与下拉悬浮通知的手势分开处理。 */
public final class NotificationClickWindow extends BaseHook {
    private static final String BAR = "com.android.systemui.statusbar.";
    private static final int FREEFORM = 5;
    private static final long CLICK_TIMEOUT_MS = 2000L;
    private final Map<View, Click> clicks = Collections.synchronizedMap(new WeakHashMap<>());
    private final ThreadLocal<Boolean> launching = new ThreadLocal<>();
    private final boolean panel;
    private final boolean banner;

    public NotificationClickWindow(boolean panel, boolean banner) {
        this.panel = panel;
        this.banner = banner;
    }

    private record Click(WeakReference<Object> entry, long time) {}

    @Override
    public void init() {
        Class<?> row = findClassIfExists(BAR + "notification.row.ExpandableNotificationRow");
        Class<?> entry = findClassIfExists(BAR + "notification.collection.NotificationEntry");
        Class<?> adapter = findClassIfExists(BAR + "notification.collection.NotificationEntryAdapter");
        Class<?> starter = findClassIfExists(BAR + "phone.StatusBarNotificationActivityStarter");
        Class<?> options = findClassIfExists(BAR + "phone.ActivityStarterUtilsKt");
        Class<?> animation = findClassIfExists("android.view.RemoteAnimationAdapter");
        if (row == null || entry == null || adapter == null || starter == null
            || options == null || animation == null) return;

        findAndChainMethod(adapter, "onEntryClicked", row, (XposedInterface.Hooker) chain -> {
            if (chain.getArg(0) instanceof View view) remember(view);
            return chain.proceed();
        });
        findAndChainMethod(starter, "startNotificationIntentPublic",
            PendingIntent.class, Intent.class, entry, row, boolean.class, boolean.class, boolean.class,
            (XposedInterface.Hooker) chain -> {
                boolean selected = consume(chain.getArg(3), chain.getArg(2), chain.getArg(0));
                Boolean previous = launching.get();
                if (selected) launching.set(Boolean.TRUE);
                else launching.remove();
                try {
                    return chain.proceed();
                } finally {
                    if (previous == null) launching.remove();
                    else launching.set(previous);
                }
            });
        findAndChainMethod(options, "createDefaultActivityOptions", animation, (XposedInterface.Hooker) chain -> {
            Object result = chain.proceed();
            if (Boolean.TRUE.equals(launching.get()) && result instanceof ActivityOptions defaults) {
                launching.remove();
                preferFreeform(defaults);
            }
            return result;
        });
    }

    // 点击后系统可能先收起横幅，再异步启动。只为同一行、同一通知保留一次短时标记。
    private void remember(View row) {
        clicks.remove(row);
        try {
            if (!unlocked(row)) return;
            Object floating = callMethod(row, "isHeadsUpState");
            if (!(floating instanceof Boolean headsUp) || !(headsUp ? banner : panel)) return;
            Object entry = callMethod(row, "getEntry");
            if (entry != null) clicks.put(row, new Click(new WeakReference<>(entry), SystemClock.uptimeMillis()));
        } catch (RuntimeException ignored) {
            // 其他版本的通知行结构不一致时保持系统行为。
        }
    }

    private boolean consume(Object row, Object entry, Object intent) {
        if (!(row instanceof View view)) return false;
        Click click = clicks.remove(view);
        if (click == null || entry == null || click.entry().get() != entry
            || SystemClock.uptimeMillis() - click.time() > CLICK_TIMEOUT_MS) return false;
        try {
            return intent instanceof PendingIntent pending && pending.isActivity() && unlocked(view);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static boolean unlocked(View row) {
        Display display = row.getDisplay();
        KeyguardManager keyguard = row.getContext().getSystemService(KeyguardManager.class);
        return display != null && display.getDisplayId() == Display.DEFAULT_DISPLAY
            && keyguard != null && !keyguard.isKeyguardLocked();
    }

    // 只调整系统正在构造的默认窗口参数，保留动画、已有窗口选择及系统启动检查。
    private static void preferFreeform(ActivityOptions options) {
        try {
            if (options.getLaunchBounds() == null && options.getLaunchDisplayId() <= 0
                && Integer.valueOf(0).equals(callMethod(options, "getLaunchWindowingMode"))) {
                callMethod(options, "setLaunchWindowingMode", FREEFORM);
            }
        } catch (RuntimeException ignored) {
            // 缺少窗口 API 时让原点击继续。
        }
    }
}
