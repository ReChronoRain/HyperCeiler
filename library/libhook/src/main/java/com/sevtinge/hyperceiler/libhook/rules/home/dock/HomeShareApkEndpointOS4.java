/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.libhook.rules.home.dock;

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
import com.sevtinge.hyperceiler.libhook.utils.api.ContextUtils;

final class HomeShareApkEndpointOS4 {
    private static final String DESCRIPTOR = "android.view.IWindowManager";
    private static final ComponentName ACTIVITY =
        new ComponentName(ProjectApi.mAppModulePkg, HomeShareApkProtocol.ACTIVITY);

    private HomeShareApkEndpointOS4() {
    }

    static void receive(Parcel data, Parcel reply, int flags) {
        boolean accepted = false;
        try {
            accepted = handle(data, flags);
        } catch (Exception failure) {
            ModuleLog.w("HyperCeiler.HomeLayout", "OS4 APK share request failed", failure);
        }
        reply.writeNoException();
        reply.writeInt(HomeShareApkProtocol.ACK);
        reply.writeInt(accepted ? 1 : 0);
    }

    private static boolean handle(Parcel data, int flags) throws Exception {
        data.enforceInterface(DESCRIPTOR);
        if ((flags & IBinder.FLAG_ONEWAY) != 0 || data.dataAvail() < 12
            || data.dataAvail() > 8 + 2 * (HomeShareApkProtocol.MAX_PACKAGE_LENGTH + 1)
            || data.readInt() != HomeShareApkProtocol.VERSION) return false;
        String packageName = data.readString();
        if (data.dataAvail() != 0 || packageName == null) return false;
        boolean probe = packageName.isEmpty();
        if (!probe && !HomeShareApkProtocol.validPackage(packageName)) return false;

        int uid = Binder.getCallingUid();
        int pid = Binder.getCallingPid();
        if (uid < 10000 || !HomeLayoutNativeEndpointOS4.verifyLauncherProcess(uid, pid))
            return false;

        UserHandle user = UserHandle.getUserHandleForUid(uid);
        long identity = Binder.clearCallingIdentity();
        try {
            Context context = ContextUtils.getContextNoError(ContextUtils.FlAG_ONLY_ANDROID);
            if (context == null || !HomeLayoutNativeEndpointOS4.shareApkEnabled()
                || !context.getSystemService(UserManager.class).isUserUnlocked(user)) return false;

            Context userContext = (Context) BaseHook.callMethod(context, "createContextAsUser", user, 0);
            if (userContext == null) return false;
            var activity = userContext.getPackageManager().getActivityInfo(ACTIVITY, 0);
            if (!activity.enabled || activity.exported || !activity.applicationInfo.enabled)
                return false;
            if (probe) return true;

            if (!context.getSystemService(PowerManager.class).isInteractive()
                || userContext.getSystemService(KeyguardManager.class).isDeviceLocked())
                return false;
            Intent intent = new Intent().setComponent(ACTIVITY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                .putExtra(Intent.EXTRA_PACKAGE_NAME, packageName);
            BaseHook.callMethod(context, "startActivityAsUser", intent, user);
            return true;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }
}
