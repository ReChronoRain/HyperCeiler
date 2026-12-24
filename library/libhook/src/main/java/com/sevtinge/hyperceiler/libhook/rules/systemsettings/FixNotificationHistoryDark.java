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
package com.sevtinge.hyperceiler.libhook.rules.systemsettings;

import android.app.Activity;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Bundle;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class FixNotificationHistoryDark extends BaseHook {

    private static final String ACTIVITY =
            "com.android.settings.notification.history.NotificationHistoryActivity";
    private static final String NIGHT_OVERLAY_NAME =
            "Theme.DeviceDefault.Settings.Dark.NoActionBar";

    @Override
    public void init() {
        findAndHookMethod(ACTIVITY, "onCreate", Bundle.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object obj = param.getThisObject();
                if (!(obj instanceof Activity)) {
                    return;
                }
                Activity act = (Activity) obj;
                Resources res = act.getResources();
                if (res == null) {
                    return;
                }
                int uiMode = res.getConfiguration().uiMode;
                if ((uiMode & Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_YES) {
                    return;
                }
                int styleId = res.getIdentifier(NIGHT_OVERLAY_NAME, "style", "android");
                if (styleId == 0) {
                    return;
                }
                Resources.Theme theme = act.getTheme();
                if (theme != null) {
                    theme.applyStyle(styleId, true);
                }
            }
        });
    }
}
