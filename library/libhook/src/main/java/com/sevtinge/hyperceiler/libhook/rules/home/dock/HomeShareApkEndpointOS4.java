/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.libhook.rules.home.dock;

import static com.sevtinge.hyperceiler.libhook.provider.HomeShareApkProtocol.EXPORT;
import static com.sevtinge.hyperceiler.libhook.provider.HomeShareApkProtocol.LAUNCHER;
import static com.sevtinge.hyperceiler.libhook.provider.HomeShareApkProtocol.UNAVAILABLE;

import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.PowerManager;
import android.os.UserHandle;
import android.os.UserManager;

import com.sevtinge.hyperceiler.common.log.ModuleLog;
import com.sevtinge.hyperceiler.common.utils.api.ProjectApi;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.provider.HomeShareApkProtocol;
import com.sevtinge.hyperceiler.libhook.rules.systemframework.others.AllowShareApkFrameworkOS4;
import com.sevtinge.hyperceiler.libhook.utils.api.ContextUtils;

final class HomeShareApkEndpointOS4 {
    private static final String DESCRIPTOR = "android.view.IWindowManager";
    private static final ComponentName ACTIVITY =
        new ComponentName(ProjectApi.mAppModulePkg, HomeShareApkProtocol.ACTIVITY);

    private HomeShareApkEndpointOS4() {
    }

    static void receive(Parcel data, Parcel reply, int flags) {
        int result = UNAVAILABLE;
        try {
            result = handle(data, flags);
        } catch (Exception failure) {
            ModuleLog.w("HyperCeiler.HomeLayout", "OS4 APK share request failed", failure);
        }
        reply.writeNoException();
        reply.writeInt(HomeShareApkProtocol.ACK);
        reply.writeInt(result);
    }

    private static int handle(Parcel data, int flags) throws Exception {
        data.enforceInterface(DESCRIPTOR);
        if ((flags & IBinder.FLAG_ONEWAY) != 0 || data.dataAvail() < 12
            || data.dataAvail() > 8 + 2 * (HomeShareApkProtocol.MAX_PACKAGE_LENGTH + 1)
            || data.readInt() != HomeShareApkProtocol.VERSION) return UNAVAILABLE;
        String packageName = data.readString();
        if (data.dataAvail() != 0 || packageName == null) return UNAVAILABLE;
        boolean probe = packageName.isEmpty();
        if (!probe && !HomeShareApkProtocol.validPackage(packageName)) return UNAVAILABLE;

        int uid = Binder.getCallingUid();
        int pid = Binder.getCallingPid();
        if (uid < 10000 || !HomeLayoutNativeEndpointOS4.verifyLauncherProcess(uid, pid))
            return UNAVAILABLE;

        UserHandle user = UserHandle.getUserHandleForUid(uid);
        long identity = Binder.clearCallingIdentity();
        try {
            Context context = ContextUtils.getContextNoError(ContextUtils.FlAG_ONLY_ANDROID);
            int mode = HomeLayoutNativeEndpointOS4.shareApkMode();
            if (context == null || mode == UNAVAILABLE
                || !context.getSystemService(UserManager.class).isUserUnlocked(user)) return UNAVAILABLE;
            if (mode == LAUNCHER) {
                return probe && AllowShareApkFrameworkOS4.isInstalled() ? LAUNCHER : UNAVAILABLE;
            }

            Context userContext = (Context) BaseHook.callMethod(context, "createContextAsUser", user, 0);
            if (userContext == null) return UNAVAILABLE;
            var activity = userContext.getPackageManager().getActivityInfo(ACTIVITY, 0);
            if (!activity.enabled || activity.exported || !activity.applicationInfo.enabled)
                return UNAVAILABLE;
            if (probe) return EXPORT;

            if (!context.getSystemService(PowerManager.class).isInteractive()
                || userContext.getSystemService(KeyguardManager.class).isDeviceLocked())
                return UNAVAILABLE;
            Intent intent = new Intent().setComponent(ACTIVITY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                .putExtra(Intent.EXTRA_PACKAGE_NAME, packageName);
            BaseHook.callMethod(context, "startActivityAsUser", intent, user);
            return EXPORT;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }
}
