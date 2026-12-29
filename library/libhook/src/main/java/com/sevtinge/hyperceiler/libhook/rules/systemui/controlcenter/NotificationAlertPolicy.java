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

/** Both settings gate the same SystemUI notification alert, without altering system policy. */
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

    // The host may be recreated for another user. Read live state from its own context.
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
