/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */

package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter;

import android.app.NotificationManager;
import android.content.Context;
import android.os.PowerManager;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/** 亮屏静音和勿扰修复共用通知提醒入口，不改写系统策略。 */
public final class NotificationAlertPolicy extends BaseHook {
    private final boolean muteInteractive;
    private final boolean respectZen;

    public NotificationAlertPolicy(boolean muteInteractive, boolean respectZen) {
        this.muteInteractive = muteInteractive;
        this.respectZen = respectZen;
    }

    @Override
    public void init() {
        if (!muteInteractive && !respectZen) return;
        hookAllMethods("com.android.systemui.statusbar.notification.policy.MiuiAlertManager",
            "buzzBeepBlink", new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    Object host = param.getThisObject();
                    if (host == null) return;
                    Object value = getObjectField(host, "mContext");
                    if (value instanceof Context context && shouldMute(context)) {
                        param.setResult(null);
                    }
                }
            });
    }

    // 切换用户时系统可能重建通知管理器，按当前用户的上下文读取实时状态。
    private boolean shouldMute(Context context) {
        if (muteInteractive) {
            PowerManager power = context.getSystemService(PowerManager.class);
            if (power != null && power.isInteractive()) return true;
        }
        if (!respectZen) return false;
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        return notifications != null && notifications.getCurrentInterruptionFilter()
            >= NotificationManager.INTERRUPTION_FILTER_PRIORITY;
    }
}
