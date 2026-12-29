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
package com.sevtinge.hyperceiler.libhook.app;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad;

import android.app.Application;

import com.hchen.database.HookBase;
import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseLoad;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.AppLockPinScramble;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.BypassAdbInstallVerify;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.DisableAutoTurnAccessibilityOff;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.DisableNetworkAssistantOfflineInfoManager;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.DisableReport;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.DisableRootedCheck;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.DisableSafepayAutoScan;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.GetBubbleAppString;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.HideXOptModeTip;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.InstallIntercept;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.IsSbnBelongToActiveBubbleApp;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.NewBoxBlur;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.NewPrivacyThumbnailBlur;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.PowerSaver;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.RemoveConversationBubbleSettingsRestriction;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.RemoveOpenAppConfirmationPopup;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.SidebarLineCustom;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.UnlockCarSicknessRelief;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.app.AddAppInfoEntry;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.app.AddAppManagerEntry;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.app.AppDefaultSort;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.app.AppDetails;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.app.AppDisable;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.app.AppRestrict;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.app.OpenByDefaultSetting;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.BatteryHealth;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.BatterySaverEnableHapticFeedback;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.BatterySaverLockFps;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.MoreBatteryInfoNew;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.PowerConsumptionRanking;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.ScreenUsedTime;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.ShowBatteryTemperatureNew;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.UnlockLowTempExtEndurance;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.UnlockSmartCharge;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery.UnlockSuperWirelessCharge;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.beauty.BeautyLightAuto;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.beauty.BeautyPc;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.beauty.BeautyPrivacy;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.other.BypassSimLockMiAccountAuth;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.other.DisableRootCheck;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.other.FuckRiskPkg;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.other.LockOneHundredPoints;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.other.NoLowBatteryWarning;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.other.RemoveSIMLockSuccessDialog;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.other.SimplifyMainFragment;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.other.SkipCountDownLimit;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.AddSideBarExpandReceiver;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.BlurSecurity;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.HideSidebarSuggestions;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.RedirectBgmRecognition;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.UnlockPadSidebar;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.game.GamePerformanceWildMode;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.game.RemoveGameToast;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.game.RemoveMacroBlackList;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.game.UnlockGunService;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.video.DisableRemoveScreenHoldOn;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.video.RemoveVideoTempLimit;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.video.UnlockVideoSomeFunc;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.video.VBVideoMode;
import com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar.video.VideoDolbyOpen;

@HookBase(targetPackage = "com.miui.securitycenter")
public class SecurityCenter extends BaseLoad {


    @Override
    public void onPackageLoaded() {
        // 先注册非 DexKit 规则，再集中注册 DexKit 规则，让 BaseLoad 单次并行批量解析所有 DexKit 规则
        // 应用管理（非 DexKit）
        initHook(new AppDefaultSort(), PrefsBridge.getStringAsInt("security_center_app_default_sort", 0) > 0);
        initHook(new AppRestrict(), PrefsBridge.getBoolean("security_center_app_restrict"));
        initHook(new AppDetails(), PrefsBridge.getBoolean("security_center_app_details"));
        initHook(AddAppInfoEntry.INSTANCE, PrefsBridge.getBoolean("security_center_aosp_app_info"));
        initHook(AddAppManagerEntry.INSTANCE, PrefsBridge.getBoolean("security_center_aosp_app_manager"));

        // 隐私保护与其他（非 DexKit）
        initHook(new AppLockPinScramble(), PrefsBridge.getBoolean("security_center_applock_pin_scramble"));
        initHook(SimplifyMainFragment.INSTANCE, PrefsBridge.getBoolean("security_center_simplify_home"));
        initHook(NoLowBatteryWarning.INSTANCE, PrefsBridge.getBoolean("security_center_remove_low_battery_reminder"));
        initHook(RemoveSIMLockSuccessDialog.INSTANCE, PrefsBridge.getBoolean("security_center_remove_simlock_success_dialog"));
        initHook(new DisableNetworkAssistantOfflineInfoManager(), PrefsBridge.getBoolean("security_center_disable_offline_info_manager"));

        // 小窗和气泡通知（非 DexKit）
        initHook(new RemoveConversationBubbleSettingsRestriction(), PrefsBridge.getBoolean("security_center_remove_conversation_bubble_settings_restriction"));
        boolean unlockSideHideFreeform = PrefsBridge.getBoolean("security_center_unlock_side_hide_freeform");
        initHook(IsSbnBelongToActiveBubbleApp.INSTANCE, unlockSideHideFreeform);
        initHook(GetBubbleAppString.INSTANCE, unlockSideHideFreeform);

        // 移除打开应用弹窗（非 DexKit）
        initHook(new RemoveOpenAppConfirmationPopup(), PrefsBridge.getBoolean("security_center_remove_open_app_confirmation_popup"));

        // 全局侧边栏（非 DexKit）
        initHook(new NewBoxBlur(), PrefsBridge.getBoolean("security_center_newbox_custom_enable"));
        initHook(SidebarLineCustom.INSTANCE, PrefsBridge.getBoolean("security_center_sidebar_line_color"));
        initHook(new AddSideBarExpandReceiver(), PrefsBridge.getBoolean("security_center_hide_sidebar"));
        String processName = Application.getProcessName();
        if (HideSidebarSuggestions.supported(processName) && PrefsBridge.getBoolean(HideSidebarSuggestions.KEY)) {
            initHook(new HideSidebarSuggestions(), true);
        }
        // 抓取日志确认侧边栏启动请求来自 :ui，其它安全中心进程无需安装此 hook。
        if ("com.miui.securitycenter:ui".equals(processName)
            && PrefsBridge.getBoolean(RedirectBgmRecognition.PREF_ENABLED)) {
            int bgmHookRoute = PrefsBridge.getStringAsInt(
                RedirectBgmRecognition.PREF_HOOK_ROUTE,
                RedirectBgmRecognition.ROUTE_SECURITY_CENTER_INSTRUMENTATION);
            if (bgmHookRoute == RedirectBgmRecognition.ROUTE_SECURITY_CENTER_INSTRUMENTATION
                || bgmHookRoute == RedirectBgmRecognition.ROUTE_SECURITY_CENTER_BINDER) {
                XposedLog.i(getTag(), getPackageName(),
                    "BGM redirect selected route=" + bgmHookRoute
                        + ", process=" + processName);
                initHook(new RedirectBgmRecognition(
                    bgmHookRoute == RedirectBgmRecognition.ROUTE_SECURITY_CENTER_INSTRUMENTATION,
                    bgmHookRoute == RedirectBgmRecognition.ROUTE_SECURITY_CENTER_BINDER
                ));
            } else {
                XposedLog.w(getTag(), getPackageName(),
                    "BGM redirect route is invalid: " + bgmHookRoute);
            }
        }

        // ==================== DexKit 规则（集中入队，统一并行解析） ====================
        // 应用管理
        initHook(new AppDisable(), PrefsBridge.getBoolean("security_center_app_disable"));
        initHook(DisableReport.INSTANCE, PrefsBridge.getBoolean("security_center_disable_ban"));
        initHook(new OpenByDefaultSetting(), PrefsBridge.getBoolean("security_center_app_default_setting"));

        // 省电与电池
        initHook(ShowBatteryTemperatureNew.INSTANCE, PrefsBridge.getBoolean("security_center_show_battery_temperature"));
        initHook(UnlockSuperWirelessCharge.INSTANCE, PrefsBridge.getBoolean("security_center_super_wireless_charge"));
        initHook(ScreenUsedTime.INSTANCE, PrefsBridge.getBoolean("security_center_unlock_screen_time"));
        initHook(new UnlockSmartCharge(), PrefsBridge.getBoolean("security_center_unlock_smart_charge"));
        initHook(BatteryHealth.INSTANCE, PrefsBridge.getBoolean("security_center_show_battery_health"));
        initHook(new UnlockLowTempExtEndurance(), PrefsBridge.getBoolean("security_center_battery_unlock_low_temp_ext_endurance"));
        initHook(MoreBatteryInfoNew.INSTANCE, PrefsBridge.getBoolean("secutity_center_battery_show_more_info"));
        initHook(BatterySaverEnableHapticFeedback.INSTANCE, PrefsBridge.getBoolean("security_center_battery_saver_enable_haptic_feedback"));
        initHook(BatterySaverLockFps.INSTANCE, PrefsBridge.getBoolean("security_center_battery_saver_lock_fps"));
        initHook(new PowerConsumptionRanking(), PrefsBridge.getBoolean("security_center_power_consumption_ranking"));

        // 隐私保护
        initHook(new HideXOptModeTip(), PrefsBridge.getBoolean("security_center_hide_xopt_mode_tip"));

        // 前置摄像助手
        initHook(BeautyLightAuto.INSTANCE, PrefsBridge.getBoolean("security_center_beauty_face") ||
                PrefsBridge.getBoolean("security_center_beauty_light_auto"));
        initHook(BeautyPrivacy.INSTANCE, PrefsBridge.getBoolean("security_center_beauty_privacy"));
        initHook(BeautyPc.INSTANCE, PrefsBridge.getBoolean("security_center_beauty_pc"));

        // 其他
        initHook(new DisableRootedCheck(), PrefsBridge.getBoolean("security_center_disable_root_check_environment"));
        initHook(new DisableSafepayAutoScan(), PrefsBridge.getBoolean("security_center_disable_safepay_auto_check"));
        initHook(new InstallIntercept(), PrefsBridge.getBoolean("security_center_install_intercept"));
        initHook(LockOneHundredPoints.INSTANCE, PrefsBridge.getBoolean("security_center_score"));
        initHook(new SkipCountDownLimit(), PrefsBridge.getBoolean("security_center_skip_count_down_limit"));
        initHook(DisableRootCheck.INSTANCE, PrefsBridge.getBoolean("security_center_disable_root_check"));
        initHook(FuckRiskPkg.INSTANCE, PrefsBridge.getBoolean("security_center_disable_send_malicious_app_notification"));
        initHook(BypassSimLockMiAccountAuth.INSTANCE, PrefsBridge.getBoolean("security_center_bypass_simlock_miaccount_auth"));
        initHook(new BypassAdbInstallVerify(), PrefsBridge.getBoolean("security_center_adb_install_verify"));
        initHook(new UnlockCarSicknessRelief(), PrefsBridge.getBoolean("security_center_unlock_car_sickness"));
        initHook(new DisableAutoTurnAccessibilityOff(), PrefsBridge.getBoolean("security_center_disable_auto_turn_accessibility_off"));

        // 全局侧边栏
        boolean isVideoFunc = PrefsBridge.getBoolean("security_center_unlock_memc") ||
                PrefsBridge.getBoolean("security_center_unlock_s_resolution") ||
                PrefsBridge.getBoolean("security_center_unlock_enhance_contours");

        initHook(NewPrivacyThumbnailBlur.INSTANCE, PrefsBridge.getBoolean("security_center_privacy_thumbnail_blur"));
        initHook(new PowerSaver(), PrefsBridge.getBoolean("security_center_power_saver"));
        initHook(BlurSecurity.INSTANCE, PrefsBridge.getBoolean("se_enable"));
        initHook(new RemoveMacroBlackList(), PrefsBridge.getBoolean("security_center_remove_macro_black_list"));
        initHook(RemoveGameToast.INSTANCE, PrefsBridge.getBoolean("security_center_remove_game_toast"));
        initHook(UnlockGunService.INSTANCE, PrefsBridge.getBoolean("security_center_unlock_gun_service"));
        initHook(DisableRemoveScreenHoldOn.INSTANCE, PrefsBridge.getBoolean("security_center_disable_remove_screen_hold_on"));
        initHook(UnlockVideoSomeFunc.INSTANCE, isVideoFunc);
        initHook(RemoveVideoTempLimit.INSTANCE, PrefsBridge.getBoolean("security_center_remove_vb_temp_limit"));
        initHook(new VideoDolbyOpen(), PrefsBridge.getBoolean("security_center_dolby_open"));
        initHook(new VBVideoMode(), PrefsBridge.getBoolean("security_center_unlock_new_vb"));
        initHook(new GamePerformanceWildMode(), PrefsBridge.getBoolean("security_center_game_performance_wild_mode"));
        initHook(UnlockPadSidebar.INSTANCE, PrefsBridge.getBoolean("security_center_unlock_pad_sidebar") && isPad());
    }
}
