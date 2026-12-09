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
package com.sevtinge.hyperceiler.utils;

import static android.os.Process.killProcess;
import static android.os.Process.myPid;
import static com.sevtinge.hyperceiler.common.log.LogStatusManager.formatLoggerStatus;
import static com.sevtinge.hyperceiler.common.utils.ShellUtils.checkRootPermission;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.view.View;

import com.sevtinge.hyperceiler.common.utils.GlassPopupBridge;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.common.utils.shell.ShellInit;
import com.sevtinge.hyperceiler.core.R;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool;
import com.sevtinge.hyperceiler.view.RestartAlertDialog;

import fan.appcompat.app.AlertDialog;

public class DialogHelper {

    public static void showDialog(Activity activity, String title, String message) {
        showDialog(activity, title, message, null);
    }

    public static void showDialog(Activity activity, String title, String message, DialogInterface.OnClickListener onClickListener) {
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, onClickListener)
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> dialog.dismiss())
                .show();
    }

    public static void showDialog(Activity activity, int title, int message, DialogInterface.OnClickListener onClickListener) {
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, onClickListener)
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> dialog.dismiss())
                .show();
    }

    public static void showDialog(Activity activity, int title, int message, DialogInterface.OnClickListener onClickListener, DialogInterface.OnClickListener onClickListener2) {
        new AlertDialog.Builder(activity)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, onClickListener)
            .setNegativeButton(android.R.string.cancel, onClickListener2)
            .show();
    }


    public static void showPositiveButtonDialog(Activity activity, String title, String message, DialogInterface.OnClickListener onClickListener) {
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, onClickListener)
                .show();
    }

    public static AlertDialog showXposedActivateDialog(Context context) {
        return new AlertDialog.Builder(context)
                .setCancelable(false)
                .setTitle(R.string.tip)
                .setMessage(R.string.hook_failed)
                .setHapticFeedbackEnabled(true)
                .setPositiveButton(R.string.exit, (dialogInterface, i) -> {
                    if (context instanceof Activity) {
                        ((Activity) context).finishAffinity();
                        killProcess(myPid());
                    }
                })
                .setNegativeButton(R.string.ignore, null)
                .show();
    }

    public static void showCrashReportDialog(Activity activity, View view) {
        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setCancelable(true);
        builder.setTitle(R.string.warn);
        builder.setView(view);
        builder.setHapticFeedbackEnabled(true);
        builder.setPositiveButton(R.string.safe_mode_cancel, (dialog, which) -> {
                    clearSafeModeState();
                    activity.finish();
                });
        builder.setNegativeButton(R.string.safe_mode_ok, (dialog, which) -> activity.finish());

        AlertDialog dialog = builder.create();
        dialog.setOnCancelListener(dialogInterface -> activity.finish());
        dialog.show();
    }

    public static void showCrashMsgDialog(Context context, String throwClassName, String throwFileName,
                                          int throwLineNumber, String throwMethodName, String longMsg, String stackTrace) {
        new AlertDialog.Builder(context)
                .setCancelable(false)
                .setTitle(R.string.safe_mode_recorder_title)
                .setMessage(
                        "[" + context.getString(R.string.safe_mode_recorder_file) + "]: " + throwFileName +
                        "\n[" + context.getString(R.string.safe_mode_recorder_class) + "]: " + throwClassName +
                        "\n[" + context.getString(R.string.safe_mode_recorder_method) + "]: " + throwMethodName +
                        "\n[" + context.getString(R.string.safe_mode_recorder_line) + "]: " + throwLineNumber +
                        "\n[" + context.getString(R.string.safe_mode_recorder_msg) + "]: " + longMsg +
                        "\n[" + context.getString(R.string.safe_mode_recorder_st) + "]: " + stackTrace)
                .setHapticFeedbackEnabled(true)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> dialog.dismiss())
                .show();
    }


    public static void showLogServiceWarnDialog(Context context) {
        new AlertDialog.Builder(context)
                .setCancelable(false)
                .setTitle(R.string.warn)
                .setMessage(context.getResources().getString(R.string.headtip_notice_dead_logger_errcode,
                    formatLoggerStatus()))
                .setHapticFeedbackEnabled(true)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    /**
     * 解除安全模式：安全模式由系统属性与 prefs 开关共同决定（任一为 true 即生效），
     * 因此必须同时清理，否则只清属性仍会一直被判定为安全模式。
     */
    private static void clearSafeModeState() {
        ShellInit.getShell().run("setprop persist.service.hyperceiler.crash.report \"\"").sync();
        PrefsBridge.removeByApp("prefs_key_system_ui_safe_mode_enable");
        PrefsBridge.removeByApp("prefs_key_home_safe_mode_enable");
        PrefsBridge.removeByApp("prefs_key_system_settings_safe_mode_enable");
        PrefsBridge.removeByApp("prefs_key_security_center_safe_mode_enable");
        PrefsBridge.removeByApp("prefs_key_demo_safe_mode_enable");
    }

    public static void showSafeModeDialog(Context context, String msg) {
        new AlertDialog.Builder(context)
                .setTitle(R.string.safe_mode_later_title)
                .setMessage(msg)
                .setHapticFeedbackEnabled(true)
                .setCancelable(false)
                .setPositiveButton(R.string.safe_mode_cancel, (dialog, which) -> {
                    clearSafeModeState();
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.safe_mode_ok, (dialog, which) -> dialog.dismiss())
                .show();
    }

    public static void showNoRootPermissionDialog(Context context) {
        new AlertDialog.Builder(context)
                .setCancelable(false)
                .setTitle(R.string.tip)
                .setMessage(R.string.root)
                .setHapticFeedbackEnabled(true)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    public static void showRestartDialog(Context context) {
        String[] names = context.getResources().getStringArray(R.array.restart_apps_name_hyperos);
        String[] packages = context.getResources().getStringArray(R.array.restart_apps_packagename);
        if (names.length == packages.length && GlassPopupBridge.showDialog(context,
            context.getString(R.string.hyperceiler_restart_quick), null, names, true,
            context.getString(R.string.soft_reboot), indices -> {
                String[] targets = new String[indices.length];
                for (int i = 0; i < indices.length; i++) targets[i] = packages[indices[i]];
                doRestart(context, targets, false);
            })) return;
        new RestartAlertDialog(context).show();
    }

    public static void showRestartDialog(Context context, String packageName) {
        String appLabel = PackagesUtils.getAppLabel(context, packageName);
        showRestartDialog(context, false, appLabel, new String[]{packageName});
    }

    public static void showRestartDialog(Context context, String appLabel, String packageName) {
        showRestartDialog(context, false, appLabel, new String[]{packageName});
    }

    public static void showRestartDialog(Context context, String appLabel, String[] packageName) {
        showRestartDialog(context, false, appLabel, packageName);
    }

    public static void showHomeRestartActions(Activity activity) {
        String[] choices = {activity.getString(R.string.home_restart_launcher), activity.getString(R.string.home_restart_zygote)};
        if (GlassPopupBridge.showDialog(activity, activity.getString(R.string.hyperceiler_restart_quick),
            null, choices, false, "", indices -> {
                if (indices[0] == 0) showRestartDialog(activity, "com.miui.home");
                else showRestartZygoteDialog(activity);
            })) return;
        new AlertDialog.Builder(activity)
            .setTitle(R.string.hyperceiler_restart_quick)
            .setItems(new CharSequence[]{activity.getString(R.string.home_restart_launcher),
                activity.getString(R.string.home_restart_zygote)}, (dialog, which) -> {
                    if (which == 0) showRestartDialog(activity, "com.miui.home");
                    else if (which == 1) showRestartZygoteDialog(activity);
                })
            .setNegativeButton(android.R.string.cancel, null)
            .show();
    }

    public static void showRestartZygoteDialog(Activity activity) {
        Runnable restart = () -> ThreadUtils.postOnBackgroundThread(() -> {
            boolean success = false;
            try {
                if (checkRootPermission() == 0) {
                    success = ShellInit.getShell().run("setprop ctl.restart zygote").sync().isResult();
                }
            } catch (RuntimeException ignored) { /* Report command failure on the UI thread. */ }
            if (!success) ThreadUtils.postOnMainThread(() -> {
                if (!activity.isFinishing() && !activity.isDestroyed()) showAlertDialog(activity, true, true);
            });
        });
        if (GlassPopupBridge.showDialog(activity, activity.getString(R.string.home_restart_zygote),
            activity.getString(R.string.home_restart_zygote_confirm), new String[0], false,
            activity.getString(R.string.soft_reboot), ignored -> restart.run())) return;
        new AlertDialog.Builder(activity)
            .setTitle(R.string.home_restart_zygote)
            .setMessage(R.string.home_restart_zygote_confirm)
            .setHapticFeedbackEnabled(true)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, (dialog, which) ->
                restart.run())
            .show();
    }

    public static void showRestartSystemDialog(Context context) {
        showRestartDialog(context, true, "", new String[]{""});
    }

    public static void showRestartDialog(Context context, boolean isRestartSystem, String appLabel, String[] packageName) {
        String isSystem = context.getResources().getString(R.string.restart_app_desc, appLabel);
        String isOther = context.getResources().getString(R.string.restart_app_desc, " " + appLabel + " ");

        isSystem = isSystem.replace("  ", " ");
        isOther = isOther.replace("  ", " ");

        isSystem = isSystem.replaceAll("^\\s+|\\s+$", "");
        isOther = isOther.replaceAll("^\\s+|\\s+$", "");

        String title = isRestartSystem ? context.getString(R.string.restart_device_title)
            : (context.getString(R.string.soft_reboot) + " " + appLabel).trim();
        if (GlassPopupBridge.showDialog(context, title, isRestartSystem ? isSystem : isOther,
            new String[0], false, context.getString(R.string.soft_reboot),
            ignored -> doRestart(context, packageName, isRestartSystem))) return;

        new AlertDialog.Builder(context)
                .setCancelable(false)
                .setTitle(context.getResources().getString(R.string.soft_reboot) + " " + appLabel)
                .setMessage(isRestartSystem ? isSystem : isOther)
                .setHapticFeedbackEnabled(true)
                .setPositiveButton(android.R.string.ok, (dialog, which) ->
                        doRestart(context, packageName, isRestartSystem)
                )
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    public static void doRestart(Context context, String[] packageName, boolean isRestartSystem) {
        boolean result;
        boolean pid = true;

        if (isRestartSystem) {
            result = ShellInit.getShell().run("reboot").sync().isResult();
        } else {
            if (checkRootPermission() != 0) {
                result = false;
            } else {
                result = AppsTool.killApps(packageName);
                pid = result;
            }
        }

        if (!result) {
            showAlertDialog(context, isRestartSystem, pid);
        }
    }

    public static void showAlertDialog(Context context, boolean isRestartSystem, boolean pid) {
        if (GlassPopupBridge.showNotice(context, context.getString(R.string.tip),
            context.getString(getErrorMessage(isRestartSystem, pid)), () -> {})) return;
        new AlertDialog.Builder(context)
            .setCancelable(false)
            .setTitle(R.string.tip)
            .setMessage(getErrorMessage(isRestartSystem, pid))
            .setHapticFeedbackEnabled(true)
            .setPositiveButton(android.R.string.ok, null)
            .show();
    }

    private static int getErrorMessage(boolean isRestartSystem, boolean pid) {
        if (isRestartSystem) {
            return R.string.reboot_failed;
        } else {
            return pid ? R.string.kill_failed : R.string.pid_failed;
        }
    }
}
