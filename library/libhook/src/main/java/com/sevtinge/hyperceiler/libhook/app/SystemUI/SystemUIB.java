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
package com.sevtinge.hyperceiler.libhook.app.SystemUI;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad;
import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion;

import com.hchen.database.HookBase;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.appbase.systemui.StatusBarActionBootstrap;
import com.sevtinge.hyperceiler.libhook.base.BaseLoad;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbarfollow.StatusBarFollowPreferences;
import com.sevtinge.hyperceiler.libhook.rules.systemsettings.AllowManageAllNotifications;
import com.sevtinge.hyperceiler.libhook.rules.systemsettings.MoreNotificationSettings;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.AutoDismissExpandedPopupsHook;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.BlurEnable;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.ControlCenterStyle;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.CustomCarrierText;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.DisableTransparent;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.ExpandNotificationKt;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.NotificationAlertPolicy;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.HideNotificationDismissButton;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.NotificationColor;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.NotificationImportanceHyperOSFix;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.NotificationWeather;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.OldWeather;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.QQSGrid;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.QSGrid;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.RedirectToNotificationChannelSetting;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.ShadeHeaderGradientBlur;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.RemoveNotifNumLimitOS4;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.UnimportantNotification;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3.AlwaysDark;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3.AmbientLight;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3.CustomBackground;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3.MediaSeekBar;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3.MediaViewLayout;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3.MediaViewSize;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3.NewUnlockCustomActions;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.tiles.AutoCollapse;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.tiles.FiveGTile;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.tiles.FixTilesList;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.tiles.GmsTile;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.tiles.GuidedAccessTile;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.tiles.NewFlashLight;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.tiles.ReduceBrightColorsTile;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.tiles.SnowLeopardModeTile;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.tiles.SunlightModeTile;
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.tiles.TaplusTile;
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.AllowThirdLockScreenUseFace;
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.ChargingInfoOS4;
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.LockscreenShortcutsOS4;
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.LinkageAnimCustomer;
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.DisableUnlockByBleToast;
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.HideLockScreenHint;
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.HideLockScreenStatusBar;
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.HideLockscreenZenMode;
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.KeepNotification;
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.LockScreenDoubleTapToSleep;
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.NotificationShowOnKeyguard;
import com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen.ScramblePIN;
import com.sevtinge.hyperceiler.libhook.rules.systemui.navigation.HideGestureLine;
import com.sevtinge.hyperceiler.libhook.rules.systemui.navigation.HandleLineCustom;
import com.sevtinge.hyperceiler.libhook.rules.systemui.navigation.NavigationCustom;
import com.sevtinge.hyperceiler.libhook.rules.systemui.navigation.RotationButtonB;
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.AutoSEffSwitchForSystemUi;
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.BrightnessPct;
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.DisableBottomBar;
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.DisableInfinitymodeGesture;
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.DisableMiuiMultiWinSwitch;
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.ForceFreeformResize;
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.GuidedAccessDialogBlock;
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.MonetThemeOverlay;
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.NotificationFreeform;
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.RemoveMiuiMultiWinSwitch;
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.UiLockApp;
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.UnlockClipboard;
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.NewPluginHelperKt;
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.QSColor;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.DoubleTapToSleep;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.HideStatusBarBeforeScreenshot;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.StatusBarClockNew;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.battery.BatteryDetailIndicator;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all.BatteryStyle;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all.DataSaverIconOS4;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all.HideVoWiFiIcon;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all.IconsFromSystemManager;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all.NotificationIconColumns;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all.SelectiveHideIconForAlarmClock;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all.StatusBarIcon;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all.WifiIconOS4;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all.SwapWiFiAndMobileNetwork;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all.WifiNetworkIndicator;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.b.HideBatteryIconB;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.v.WifiStandard;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.island.HideStrongToast;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.island.UnlockFocus;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.mobile.DualRowSignalHookV;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.mobile.MobilePublicHookV;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.mobile.MobileTypeSingle2Hook;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.mobile.MobileTypeTextCustom;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.network.NetworkSpeedSec;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.network.NetworkSpeedSpacing;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.network.NewNetworkSpeed;
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.network.NewNetworkSpeedStyle;
import com.sevtinge.hyperceiler.libhook.rules.systemframework.others.UnlockAlwaysOnDisplay;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.Keyguard;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.MiuiStub;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.MediaControlBgFactory;

import java.util.Objects;

@HookBase(targetPackage = "com.android.systemui", minSdk = 36)
public class SystemUIB extends BaseLoad {


    @Override
    public void onPackageLoaded() {
        final boolean os4 = isHyperOSVersion(4f);
        if (StatusBarFollowPreferences.BUILD_READY) {
            initHook(new com.sevtinge.hyperceiler.libhook.rules.systemui.barfollow.StatusBarFollowSystemUi(), PrefsBridge.getBoolean(
                StatusBarFollowPreferences.KEY_RESTORE_STATUS_BAR_FOLLOW,
                StatusBarFollowPreferences.DEFAULT_RESTORE_STATUS_BAR_FOLLOW));
        }
        initHook(new com.sevtinge.hyperceiler.libhook.rules.home.recent.HomeHideRecentCardsOS4(),
            os4);
        initHook(new com.sevtinge.hyperceiler.libhook.rules.home.gesture.HomeExtraGesturesOS4(),
            os4);
        initHook(new com.sevtinge.hyperceiler.libhook.rules.home.gesture.HomeQuickSwitchSystemUIOS4(),
            os4);
        initHook(new com.sevtinge.hyperceiler.libhook.rules.home.dock.DockGlassRendererSystemUI(),
            os4);
        MiuiStub.createHook();
        initHook(new com.sevtinge.hyperceiler.libhook.rules.systemui.navigation.BackGestureWidthOS4(),
            os4);
        if (os4 && android.os.Build.VERSION.SDK_INT == 37) {
            boolean volume = PrefsBridge.getBoolean("system_ui_disable_volume");
            boolean power = PrefsBridge.getBoolean("system_ui_disable_power");
            if (volume || power) {
                initHook(new com.sevtinge.hyperceiler.libhook.rules.systemui.NativeDialogsOS4(volume, power));
            }
        }
        final boolean hideLine = PrefsBridge.getBoolean("system_ui_hide_navigation_bar");
        final boolean customLine = PrefsBridge.getBoolean("system_ui_navigation_handle_custom");
        if (os4) {
            // The hide switch disables its dependents but keeps their saved choices.
            initHook(new HandleLineCustom(), customLine && !hideLine);
            initHook(new NavigationCustom(), PrefsBridge.getBoolean("system_ui_navigation_custom"));
        }
        // PluginHelper
        initHook(NewPluginHelperKt.INSTANCE);
        // Actions
        initHook(new StatusBarActionBootstrap(), PrefsBridge.getBoolean("home_gesture_enable")
            || com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion(4f));

        // 锁屏
        initHook(HideLockScreenHint.INSTANCE, PrefsBridge.getBoolean("system_ui_lock_screen_unlock_tip"));
        initHook(HideLockScreenStatusBar.INSTANCE, PrefsBridge.getBoolean("system_ui_lock_screen_hide_status_bar"));
        initHook(NotificationShowOnKeyguard.INSTANCE, PrefsBridge.getBoolean("system_ui_lock_screen_unlock_notification_restrict"));
        initHook(KeepNotification.INSTANCE, PrefsBridge.getBoolean("system_ui_lock_screen_keep_notification"));
        initHook(HideLockscreenZenMode.INSTANCE, PrefsBridge.getBoolean("system_ui_lock_screen_not_disturb_mode"));
        initHook(new ScramblePIN(), PrefsBridge.getBoolean("system_ui_lock_screen_scramble_pin"));
        initHook(AllowThirdLockScreenUseFace.INSTANCE, PrefsBridge.getBoolean("system_ui_lock_screen_allow_third_face"));
        initHook(new DisableUnlockByBleToast(), PrefsBridge.getBoolean("system_ui_lock_screen_disable_unlock_by_ble_toast"));
        initHook(LockScreenDoubleTapToSleep.INSTANCE, PrefsBridge.getBoolean("system_ui_lock_screen_double_lock"));
        if (os4 && !isPad()) {
            initHook(LockscreenShortcutsOS4.INSTANCE, Keyguard.getLeftButtonType() != 0
                || PrefsBridge.getBoolean("system_ui_lock_screen_hide_camera"));
            initHook(new LinkageAnimCustomer(), PrefsBridge.getBoolean("system_ui_lock_screen_linkage_anim"));
            initHook(ChargingInfoOS4.INSTANCE, PrefsBridge.getBoolean("system_ui_lock_screen_show_charging_cv"));
        }

        // 状态栏图标
        initHook(new StatusBarIcon(), true);
        initHook(new WifiIconOS4(),
            com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion(4f));
        initHook(new DataSaverIconOS4(),
            com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion(4f));
        initHook(new IconsFromSystemManager(), true);
        initHook(WifiStandard.INSTANCE, PrefsBridge.getStringAsInt("system_ui_status_bar_icon_wifi_standard", 0) > 0);
        initHook(WifiNetworkIndicator.INSTANCE, PrefsBridge.getBoolean("system_ui_status_bar_icon_wifi_network_indicator_new"));
        initHook(HideVoWiFiIcon.INSTANCE, PrefsBridge.getBoolean("system_ui_status_bar_icon_vowifi") || PrefsBridge.getBoolean("system_ui_status_bar_icon_volte"));
        initHook(new SelectiveHideIconForAlarmClock(), PrefsBridge.getStringAsInt("system_ui_status_bar_icon_alarm_clock", 0) == 3 && PrefsBridge.getInt("system_ui_status_bar_icon_alarm_clock_n", 0) > 0);
        initHook(new NotificationIconColumns(), PrefsBridge.getBoolean("system_ui_status_bar_notification_icon_maximum_enable"));
        initHook(NotificationImportanceHyperOSFix.INSTANCE, PrefsBridge.getBoolean("system_settings_more_notification_settings"));
        initHook(new MoreNotificationSettings(), PrefsBridge.getBoolean("system_settings_more_notification_settings"));

        // 电池相关
        boolean isHideBatteryIcon = PrefsBridge.getBoolean("system_ui_status_bar_battery_icon") ||
            PrefsBridge.getBoolean("system_ui_status_bar_battery_percent") ||
            PrefsBridge.getBoolean("system_ui_status_bar_battery_percent_mark") ||
            PrefsBridge.getBoolean("system_ui_status_bar_battery_charging");
        initHook(HideBatteryIconB.INSTANCE, isHideBatteryIcon);
        initHook(BatteryStyle.INSTANCE, PrefsBridge.getBoolean("system_ui_status_bar_battery_style_enable_custom") ||
            PrefsBridge.getBoolean("system_ui_status_bar_battery_style_change_location"));
        initHook(BatteryDetailIndicator.INSTANCE, PrefsBridge.getBoolean("system_ui_statusbar_battery_detail_enable"));

        // 网速指示器
        if (PrefsBridge.getBoolean("system_ui_statusbar_network_speed_all_status_enable")) {
            initHook(NewNetworkSpeed.INSTANCE, true);
            initHook(NewNetworkSpeedStyle.INSTANCE, true);
            initHook(new NetworkSpeedSpacing(), true);
            initHook(new NetworkSpeedSec(), PrefsBridge.getBoolean("system_ui_statusbar_network_speed_sec_unit"));
        }

        // 时钟指示器
        initHook(StatusBarClockNew.INSTANCE, PrefsBridge.getBoolean("system_ui_statusbar_clock_all_status_enable"));

        // 焦点歌词
        /*if (PrefsBridge.getBoolean("system_ui_statusbar_music_switch")) {
            initHook(FocusNotifLyric.INSTANCE);
            initHook(HideFakeStatusBar.INSTANCE, PrefsBridge.getBoolean("system_ui_statusbar_music_hide_clock") && !isPad());
        }*/

        if (PrefsBridge.getBoolean("system_ui_unlock_all_focus")) {
            initHook(new UnlockFocus());
        }


        // 灵动舞台
        initHook(HideStrongToast.INSTANCE, PrefsBridge.getBoolean("system_ui_status_bar_hide_smart_strong_toast"));

        // 导航栏
        // Hides only the drawn gesture line via color replacements; keeps touch area intact.
        initHook(new HideGestureLine(), hideLine && (os4 || !customLine));
        initHook(RotationButtonB.INSTANCE, PrefsBridge.getStringAsInt("system_framework_other_rotation_button_int", 0) != 0);

        // 控制与通知中心
        initHook(new RemoveNotifNumLimitOS4(),
            com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion(4f)
                && PrefsBridge.getBoolean("system_ui_control_center_remove_notif_num_limit"));
        initHook(new QSColor(), PrefsBridge.getBoolean("system_ui_control_center_qs_open_color") || PrefsBridge.getBoolean("system_ui_control_center_qs_big_open_color"));
        initHook(OldWeather.INSTANCE, PrefsBridge.getBoolean("system_ui_control_center_show_weather"));
        initHook(NotificationWeather.INSTANCE, PrefsBridge.getBoolean("system_ui_control_center_show_weather"));
        initHook(AutoDismissExpandedPopupsHook.INSTANCE, PrefsBridge.getBoolean("system_ui_control_center_auto_clean_expand_notification"));
        initHook(ExpandNotificationKt.INSTANCE, !PrefsBridge.getStringSet("system_ui_control_center_expand_notification").isEmpty());
        initHook(new UnimportantNotification(), PrefsBridge.getBoolean("system_ui_control_center_unimportant_notification"));
        initHook(RedirectToNotificationChannelSetting.INSTANCE, PrefsBridge.getBoolean("system_ui_control_center_redirect_notice"));
        boolean muteInteractive = PrefsBridge.getBoolean("system_ui_control_center_mute_visible_notice");
        boolean respectZen = PrefsBridge.getBoolean("system_ui_control_center_zen_fix");
        if (muteInteractive || respectZen) {
            initHook(new NotificationAlertPolicy(muteInteractive, respectZen));
        }
        initHook(new DisableTransparent(), PrefsBridge.getBoolean("system_ui_control_center_notification_disable_transparent"));
        initHook(HideNotificationDismissButton.INSTANCE, PrefsBridge.getBoolean("system_ui_control_center_hide_clear_all"));
        initHook(ControlCenterStyle.INSTANCE, PrefsBridge.getBoolean("system_control_center_unlock_old"));
        initHook(CustomCarrierText.INSTANCE, PrefsBridge.getStringAsInt("system_ui_control_center_hide_operator", 0) != 0);
        initHook(new NotificationColor(), PrefsBridge.getBoolean("system_ui_control_center_opt_notification_element_background_color"));
        if (os4) {
            initHook(new ShadeHeaderGradientBlur(), PrefsBridge.getBoolean("system_ui_shade_header_gradient_blur"));
            initHook(new BlurEnable(), PrefsBridge.getBoolean("system_ui_control_center_statusbar_blur"));
            initHook(new QSGrid(), PrefsBridge.getBoolean("system_control_center_old_enable"));
            initHook(new QQSGrid(), PrefsBridge.getBoolean("system_control_center_old_enable"));
        }

        // 磁贴
        initHook(new AutoCollapse(), PrefsBridge.getBoolean("system_ui_control_auto_close"));
        initHook(new SnowLeopardModeTile(), PrefsBridge.getBoolean("system_ui_control_center_snow_leopard_mode"));
        initHook(new GmsTile(), PrefsBridge.getBoolean("security_center_gms_open"));
        initHook(new ReduceBrightColorsTile(), PrefsBridge.getBoolean("security_center_reduce_bright_colors_tile"));
        initHook(new GuidedAccessTile(),
            PrefsBridge.getBoolean("system_framework_guided_access")
                && PrefsBridge.getBoolean("system_framework_guided_access_tile", true));
        initHook(NewFlashLight.INSTANCE, PrefsBridge.getStringAsInt("security_flash_light_switch", 0) != 0);
        initHook(new SunlightModeTile(),
            PrefsBridge.getStringAsInt("system_control_center_sunshine_new_mode_high", 0) != 0 ||
                PrefsBridge.getStringAsInt("system_control_center_sunshine_new_mode", 0) != 0
        );
        initHook(new FixTilesList(), PrefsBridge.getBoolean("system_ui_control_center_fix_tiles_list"));
        initHook(new TaplusTile(), os4 && PrefsBridge.getBoolean("security_center_taplus"));

        // Media Card
        int ncBgMode = PrefsBridge.getStringAsInt("system_ui_control_center_media_control_background_mode", 0);
        int diBgMode = PrefsBridge.getStringAsInt("system_ui_island_media_control_background_mode", 0);
        initHook(NewUnlockCustomActions.INSTANCE, PrefsBridge.getBoolean("system_ui_control_center_media_control_unlock_custom_actions"));
        // OS4 resolves its typed Monet palettes in CustomBackgroundOS4; the
        // legacy factory expects the removed Style enum and OS3 controllers.
        initHook(MediaControlBgFactory.INSTANCE, (ncBgMode != 0 || diBgMode != 0)
            && !com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion(4f));
        initHook(CustomBackground.INSTANCE, ncBgMode != 0 || diBgMode != 0);
        initHook(MediaViewLayout.INSTANCE, PrefsBridge.getBoolean("system_ui_control_center_media_control_media_button_layout_switch")
            || PrefsBridge.getBoolean("system_ui_island_media_control_media_button_layout_switch"));
        initHook(MediaViewSize.INSTANCE, PrefsBridge.getBoolean("system_ui_control_center_media_control_media_button_size_switch") || PrefsBridge.getBoolean("system_ui_island_media_control_media_button_size_switch"));
        initHook(MediaSeekBar.INSTANCE, PrefsBridge.getBoolean("system_ui_control_center_media_control_progress_on") ||
            PrefsBridge.getBoolean("system_ui_island_media_control_progress_on"));
        initHook(AmbientLight.INSTANCE, ncBgMode == 0 || diBgMode == 0);
        initHook(AlwaysDark.INSTANCE, ncBgMode == 0 && PrefsBridge.getBoolean("system_ui_control_center_media_control_always_dark"));

        // Other
        initHook(DoubleTapToSleep.INSTANCE, PrefsBridge.getBoolean("system_ui_status_bar_double_tap_to_sleep"));
        initHook(new HideStatusBarBeforeScreenshot(), PrefsBridge.getBoolean("system_ui_status_bar_hide_icon"));
        initHook(new UnlockAlwaysOnDisplay(), os4 && PrefsBridge.getBoolean("aod_unlock_always_on_display_hyper"));

        initHook(new GuidedAccessDialogBlock(),
            PrefsBridge.getBoolean("system_framework_guided_access")
                && PrefsBridge.getBoolean("system_framework_guided_access_block_dialog"));
        initHook(new MonetThemeOverlay(), PrefsBridge.getBoolean("system_ui_monet_overlay_custom"));
        initHook(new AllowManageAllNotifications(), PrefsBridge.getBoolean("system_framework_allow_manage_all_notifications"));
        initHook(new NotificationFreeform(), PrefsBridge.getBoolean("system_ui_notification_freeform"));
        initHook(new BrightnessPct(), PrefsBridge.getBoolean("system_showpct_title"));
        initHook(DisableMiuiMultiWinSwitch.INSTANCE, PrefsBridge.getBoolean("system_ui_disable_miui_multi_win_switch"));
        initHook(RemoveMiuiMultiWinSwitch.INSTANCE, PrefsBridge.getBoolean("system_ui_remove_miui_multi_win_switch"));
        initHook(DisableBottomBar.INSTANCE, PrefsBridge.getBoolean("system_ui_disable_bottombar"));
        initHook(UnlockClipboard.INSTANCE, PrefsBridge.getBoolean("system_ui_unlock_clipboard"));
        initHook(new UiLockApp(), PrefsBridge.getBoolean("system_framework_guided_access") && PrefsBridge.getBoolean("system_framework_guided_access_status"));

        if (PrefsBridge.getBoolean("misound_bluetooth")) {
            initHook(new AutoSEffSwitchForSystemUi());
        }

        if (isPad()) {
            isPadLoaded();
        } else {
            isPhoneLoaded();
        }
    }

    private void isPhoneLoaded() {
        initHook(SwapWiFiAndMobileNetwork.INSTANCE, PrefsBridge.getBoolean("system_ui_status_bar_swap_wifi_and_mobile_network"));
        // 移动网络图标
        boolean isEnabledDualRowSignal = PrefsBridge.getBoolean("system_ui_statusbar_network_icon_enable");
        initHook(new DualRowSignalHookV(), isEnabledDualRowSignal && !(
                PrefsBridge.getStringAsInt("system_ui_status_bar_icon_mobile_network_signal_mode", 0) != 0 ||
                PrefsBridge.getBoolean("system_ui_status_bar_icon_mobile_network_hide_card_1") ||
                PrefsBridge.getBoolean("system_ui_status_bar_icon_mobile_network_hide_card_2")
            )
        );
        initHook(new MobilePublicHookV(), isEnabledDualRowSignal ||
            PrefsBridge.getStringAsInt("system_ui_status_bar_icon_mobile_network_signal_mode", 0) != 0 ||
            PrefsBridge.getBoolean("system_ui_status_bar_icon_mobile_network_hide_card_1") ||
            PrefsBridge.getBoolean("system_ui_status_bar_icon_mobile_network_hide_card_2") ||
            PrefsBridge.getBoolean("system_ui_status_bar_mobile_hide_roaming_icon") ||
            PrefsBridge.getBoolean("system_ui_status_bar_mobile_indicator") ||
            PrefsBridge.getStringAsInt("system_ui_status_bar_icon_small_hd", 0) != 0 ||
            PrefsBridge.getStringAsInt("system_ui_status_bar_icon_big_hd", 0) != 0);
        initHook(MobileTypeSingle2Hook.INSTANCE, isEnabledDualRowSignal ||
            PrefsBridge.getStringAsInt("system_ui_status_bar_icon_show_mobile_network_type", 0) != 0 ||
            PrefsBridge.getBoolean("system_ui_statusbar_mobile_type_enable"));
        initHook(MobileTypeTextCustom.INSTANCE, !Objects.equals(PrefsBridge.getString("system_ui_status_bar_mobile_type_custom", ""), ""));

        // 磁贴
        initHook(new FiveGTile(), PrefsBridge.getStringAsInt("system_control_center_5g_new_tile", 0) != 0);
    }

    private void isPadLoaded() {
        // Other
        initHook(DisableInfinitymodeGesture.INSTANCE, PrefsBridge.getBoolean("system_ui_disable_infinitymode_gesture"));
        // 强制所有应用支持无极缩放 2.0
        initHook(new ForceFreeformResize(), PrefsBridge.getBoolean("system_ui_force_freeform_resize"));
    }
}
