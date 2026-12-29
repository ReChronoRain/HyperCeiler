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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all;


import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion;

import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.provider.Settings;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class NotificationIconColumns extends BaseHook {

    private static final String STATE_CONTEXT = "NotificationIconColumns.context";
    private static final String STATE_USER_ID = "NotificationIconColumns.userId";
    private Context mContext;
    private int mCurrentUserId;
    private boolean mObserverRegistered;

    @Override
    public void init() {
        // The slider's default is not persisted until the user moves it.
        int maxIconsNum = PrefsBridge.getInt("system_ui_status_bar_notification_icon_maximum", 3);
        initHooks(maxIconsNum);

        mContext = getHotReloadRuntimeState(STATE_CONTEXT, Context.class);
        Integer restoredUserId = getHotReloadRuntimeState(STATE_USER_ID, Integer.class);
        if (restoredUserId != null) {
            mCurrentUserId = restoredUserId;
        }
        if (mContext != null) {
            registerObserver(mContext);
            updateSettingsState();
        }
    }

    private void initHooks(int maxIconsNum) {
        String observerClass = isMoreAndroidVersion(36)
            ? "com.android.systemui.statusbar.policy.StatusBarIconObserver"
            : "com.android.systemui.statusbar.policy.NotificationIconObserver";

        hookAllConstructors(observerClass, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                mContext = (Context) getObjectField(param.getThisObject(), "mContext");
                mCurrentUserId = (int) getObjectField(param.getThisObject(), "mCurrentUserId");
                putHotReloadRuntimeState(STATE_CONTEXT, mContext);
                putHotReloadRuntimeState(STATE_USER_ID, mCurrentUserId);
                registerObserver(mContext);
            }
        });

        findAndHookMethod(observerClass + "$1", "onUserChanged", int.class, Context.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                mCurrentUserId = (int) param.getArgs()[0];
                putHotReloadRuntimeState(STATE_USER_ID, mCurrentUserId);
                updateSettingsState();
            }
        });

        IMethodHook setMaxIconsHook = new IMethodHook() {
            @Override
            public void before(HookParam param) {
                setObjectField(param.getThisObject(), "mMaxIcons", maxIconsNum);
            }
        };

        String containerClass = "com.android.systemui.statusbar.phone.NotificationIconContainer";
        findAndHookMethod(containerClass, "calculateIconXTranslations", setMaxIconsHook);
        findAndHookMethod(containerClass, "onMeasure", int.class, int.class, setMaxIconsHook);
    }

    private void registerObserver(Context context) {
        if (context == null || mObserverRegistered) return;
        ContentObserver observer = new ContentObserver(new Handler(context.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange, Uri uri) {
                updateSettingsState();
            }
        };

        context.getContentResolver().registerContentObserver(
            Settings.System.getUriFor("status_bar_show_notification_icon"),
            false, observer
        );
        mObserverRegistered = true;
        registerContentObserverHotReloadCleanup(context.getContentResolver(), observer);
        updateSettingsState();
    }

    private void updateSettingsState() {
        if (mContext == null) return;
        getSettingsInt(mContext, mCurrentUserId);
    }

    private void getSettingsInt(Context context, int userId) {
        try {
            callStaticMethod(Settings.System.class, "getIntForUser",
                context.getContentResolver(), "status_bar_show_notification_icon", 1, userId);
        } catch (Throwable ignored) {
        }
    }
}
