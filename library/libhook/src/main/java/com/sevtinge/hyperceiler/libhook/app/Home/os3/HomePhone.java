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
package com.sevtinge.hyperceiler.libhook.app.Home.os3;

import com.hchen.database.HookBase;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseLoad;
import com.sevtinge.hyperceiler.libhook.rules.home.AnimDurationRatio;
import com.sevtinge.hyperceiler.libhook.rules.home.DisablePrestart;
import com.sevtinge.hyperceiler.libhook.rules.home.ScreenSwipe;
import com.sevtinge.hyperceiler.libhook.rules.home.SeekPoints;
import com.sevtinge.hyperceiler.libhook.rules.home.SetDeviceLevel;
import com.sevtinge.hyperceiler.libhook.rules.home.UnlockHotseatIcon;
import com.sevtinge.hyperceiler.libhook.rules.home.dock.DockCustomNew;
import com.sevtinge.hyperceiler.libhook.rules.home.dock.ShowDockIconTitle;
import com.sevtinge.hyperceiler.libhook.rules.home.drawer.AllAppsContainerViewSuperBlur;
import com.sevtinge.hyperceiler.libhook.rules.home.drawer.AppDrawer;
import com.sevtinge.hyperceiler.libhook.rules.home.drawer.PinyinArrangement;
import com.sevtinge.hyperceiler.libhook.rules.home.folder.BigFolderItemMaxCount;
import com.sevtinge.hyperceiler.libhook.rules.home.folder.FolderAutoClose;
import com.sevtinge.hyperceiler.libhook.rules.home.folder.FolderColumns;
import com.sevtinge.hyperceiler.libhook.rules.home.folder.FolderVerticalSpacing;
import com.sevtinge.hyperceiler.libhook.rules.home.gesture.BackGestureHaptic;
import com.sevtinge.hyperceiler.libhook.rules.home.gesture.CornerSlide;
import com.sevtinge.hyperceiler.libhook.rules.home.gesture.DoubleTap;
import com.sevtinge.hyperceiler.libhook.rules.home.gesture.GestureLine;
import com.sevtinge.hyperceiler.libhook.rules.home.gesture.PredictiveBackProgress;
import com.sevtinge.hyperceiler.libhook.rules.home.gesture.ShakeDevice;
import com.sevtinge.hyperceiler.libhook.rules.home.layout.HotSeatsHeight;
import com.sevtinge.hyperceiler.libhook.rules.home.layout.HotSeatsMarginBottom;
import com.sevtinge.hyperceiler.libhook.rules.home.layout.HotSeatsMarginTop;
import com.sevtinge.hyperceiler.libhook.rules.home.layout.IndicatorMarginBottom;
import com.sevtinge.hyperceiler.libhook.rules.home.layout.LayoutRules;
import com.sevtinge.hyperceiler.libhook.rules.home.layout.SearchBarMarginBottom;
import com.sevtinge.hyperceiler.libhook.rules.home.layout.SearchBarMarginWidth;
import com.sevtinge.hyperceiler.libhook.rules.home.layout.WorkspacePadding;
import com.sevtinge.hyperceiler.libhook.rules.home.navigation.BackGestureAreaHeight;
import com.sevtinge.hyperceiler.libhook.rules.home.navigation.BackGestureAreaWidth;
import com.sevtinge.hyperceiler.libhook.rules.home.navigation.DisableFullScreenBackGesture;
import com.sevtinge.hyperceiler.libhook.rules.home.other.AllowShareApk;
import com.sevtinge.hyperceiler.libhook.rules.home.other.FreeformShortcutMenu;
import com.sevtinge.hyperceiler.libhook.rules.home.other.HomeMode;
import com.sevtinge.hyperceiler.libhook.rules.home.other.InfiniteScroll;
import com.sevtinge.hyperceiler.libhook.rules.home.other.ShortcutItemCount;
import com.sevtinge.hyperceiler.libhook.rules.home.other.ShowAllHideApp;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.AlwaysShowCleanUp;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.BackgroundBlur;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.CardTextColor;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.CardTextSize;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.FreeformCardBackgroundColor;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.GuidedAccessHome;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.HideRecentCard;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.HideStatusBarWhenEnterRecent;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.RealMemory;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.RecentResource;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.RecentText;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.RemoveCardAnim;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.RemoveIcon;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.TaskViewHeaderTitlePadding;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.TaskViewHeight;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.TaskViewHorizontal;
import com.sevtinge.hyperceiler.libhook.rules.home.recent.TaskViewVertical;
import com.sevtinge.hyperceiler.libhook.rules.home.title.BigIconCorner;
import com.sevtinge.hyperceiler.libhook.rules.home.title.DisableHideApp;
import com.sevtinge.hyperceiler.libhook.rules.home.title.DownloadAnimation;
import com.sevtinge.hyperceiler.libhook.rules.home.title.EnableIconMonetColor;
import com.sevtinge.hyperceiler.libhook.rules.home.title.EnableIconMonoChrome;
import com.sevtinge.hyperceiler.libhook.rules.home.title.FakeNonDefaultIcon;
import com.sevtinge.hyperceiler.libhook.rules.home.title.HideNewInstallIndicator;
import com.sevtinge.hyperceiler.libhook.rules.home.title.HideReportText;
import com.sevtinge.hyperceiler.libhook.rules.home.title.IconMessageColorCustom;
import com.sevtinge.hyperceiler.libhook.rules.home.title.IconSize;
import com.sevtinge.hyperceiler.libhook.rules.home.title.IconTitleColor;
import com.sevtinge.hyperceiler.libhook.rules.home.title.IconTitleCustomization;
import com.sevtinge.hyperceiler.libhook.rules.home.title.TitleFontSize;
import com.sevtinge.hyperceiler.libhook.rules.home.widget.AllWidgetAnimation;
import com.sevtinge.hyperceiler.libhook.rules.home.widget.AllowMoveAllWidgetToMinus;
import com.sevtinge.hyperceiler.libhook.rules.home.widget.AlwaysShowMiuiWidget;

import java.util.Objects;

@HookBase(targetPackage = "com.miui.home", deviceType = 2, minOSVersion = 3.0F, maxOSVersion = 3.0F)
public class HomePhone extends BaseLoad {

    @Override
    public void onPackageLoaded() {
        boolean gesturesEnabled = PrefsBridge.getBoolean("home_gesture_enable");
        boolean hasCornerGestureAction = PrefsBridge.getInt("home_navigation_assist_left_slide_action", 0) > 0
            || PrefsBridge.getInt("home_navigation_assist_right_slide_action", 0) > 0;
        boolean hasScreenSwipeAction = PrefsBridge.getInt("home_gesture_up_swipe_action", 0) > 0
            || PrefsBridge.getInt("home_gesture_down_swipe_action", 0) > 0
            || PrefsBridge.getInt("home_gesture_up_swipe2_action", 0) > 0
            || PrefsBridge.getInt("home_gesture_down_swipe2_action", 0) > 0;
        boolean hasGestureLineAction = PrefsBridge.getInt("home_gesture_line_long_press_action", 0) > 0
            || PrefsBridge.getInt("home_gesture_line_double_click_action", 0) > 0;

        // 手势
        initHook(new DisableFullScreenBackGesture(), PrefsBridge.getBoolean("home_navigation_disable_full_screen_back_gesture"));
        initHook(new BackGestureHaptic(), PrefsBridge.getStringAsInt("home_gesture_back_haptic", 0) != 0);
        initHook(new PredictiveBackProgress(), PrefsBridge.getBoolean("home_navigation_predictive_progress"));
        initHook(new CornerSlide(), gesturesEnabled && hasCornerGestureAction);
        initHook(new DoubleTap(), gesturesEnabled && PrefsBridge.getInt("home_gesture_double_tap_action", 0) > 0);
        initHook(new ScreenSwipe(), gesturesEnabled && hasScreenSwipeAction);
        initHook(new ShakeDevice(), gesturesEnabled && PrefsBridge.getInt("home_gesture_shake_action", 0) > 0);
        initHook(GestureLine.INSTANCE, gesturesEnabled && hasGestureLineAction);
        initHook(new BackGestureAreaHeight(), PrefsBridge.getInt("home_navigation_back_area_height", 60) != 60);
        initHook(new BackGestureAreaWidth(), PrefsBridge.getInt("home_navigation_back_area_width", 100) != 100);

        // 布局
        initHook(new SeekPoints(), PrefsBridge.getStringAsInt("home_other_seek_points", 0) > 0);
        initHook(LayoutRules.INSTANCE, PrefsBridge.getBoolean("home_layout_unlock_grids_new") ||
            PrefsBridge.getBoolean("home_layout_workspace_padding_bottom_enable") ||
            PrefsBridge.getBoolean("home_layout_workspace_padding_top_enable") ||
            PrefsBridge.getBoolean("home_layout_workspace_padding_horizontal_enable"));
        // initHook(new UnlockGridsNoWord(), PrefsBridge.getBoolean("home_layout_unlock_grids_no_word"));
        initHook(new WorkspacePadding(),
            PrefsBridge.getBoolean("home_layout_workspace_padding_bottom_enable") ||
                PrefsBridge.getBoolean("home_layout_workspace_padding_top_enable") ||
                PrefsBridge.getBoolean("home_layout_workspace_padding_horizontal_enable")
        );
        initHook(new IndicatorMarginBottom(), PrefsBridge.getBoolean("home_layout_indicator_margin_bottom_enable"));
        initHook(new HotSeatsHeight(), PrefsBridge.getBoolean("home_layout_hotseats_height_enable"));
        initHook(new HotSeatsMarginTop(), PrefsBridge.getBoolean("home_layout_hotseats_margin_top_enable"));
        initHook(new HotSeatsMarginBottom(), PrefsBridge.getBoolean("home_layout_hotseats_margin_bottom_enable"));
        initHook(new SearchBarMarginWidth(), PrefsBridge.getBoolean("home_layout_searchbar_width_enable"));
        initHook(new SearchBarMarginBottom(), (PrefsBridge.getInt("home_layout_searchbar_margin_bottom", 0) > 0) &&
            PrefsBridge.getBoolean("home_layout_searchbar_margin_bottom_enable"));
        initHook(FolderColumns.INSTANCE, PrefsBridge.getStringAsInt("home_folder_title_pos", 0) != 0 ||
            PrefsBridge.getBoolean("home_folder_width") ||
            PrefsBridge.getInt("home_folder_columns", 3) != 3);
        initHook(FolderVerticalSpacing.INSTANCE, PrefsBridge.getBoolean("home_folder_vertical_spacing_enable"));

        // 底栏
        initHook(new UnlockHotseatIcon(), PrefsBridge.getBoolean("home_dock_unlock_hotseat"));
        initHook(ShowDockIconTitle.INSTANCE, PrefsBridge.getBoolean("home_dock_icon_title"));
        initHook(DockCustomNew.INSTANCE, PrefsBridge.getBoolean("home_dock_bg_custom_enable"));
        // initHook(DisableRecentsIcon.INSTANCE, PrefsBridge.getBoolean("home_dock_disable_recents_icon"));
        // initHook(SlideUpOnlyShowDock.INSTANCE, PrefsBridge.getBoolean("home_dock_slide_up_only_show_dock") && !PrefsBridge.getBoolean("home_dock_hide_dock"));
        // initHook(HideDock.INSTANCE, PrefsBridge.getBoolean("home_dock_hide_dock"));

        // 抽屉
        initHook(AppDrawer.INSTANCE, PrefsBridge.getBoolean("home_drawer_all") ||
            PrefsBridge.getBoolean("home_drawer_editor"));
        initHook(new AllAppsContainerViewSuperBlur(), PrefsBridge.getBoolean("home_drawer_blur_super"));
        initHook(new PinyinArrangement(), PrefsBridge.getBoolean("home_drawer_pinyin"));

        // 最近任务
        initHook(new BackgroundBlur(), PrefsBridge.getBoolean("home_recent_blur"));
        initHook(RealMemory.INSTANCE, PrefsBridge.getBoolean("home_recent_show_real_memory"));
        initHook(RemoveCardAnim.INSTANCE, PrefsBridge.getBoolean("home_recent_modify_animation"));
        initHook(HideRecentCard.INSTANCE, !PrefsBridge.getStringSet("home_recent_hide_card").isEmpty());
        initHook(HideStatusBarWhenEnterRecent.INSTANCE, PrefsBridge.getBoolean("home_recent_hide_status_bar_in_task_view"));
        initHook(AlwaysShowCleanUp.INSTANCE, PrefsBridge.getBoolean("always_show_clean_up") || PrefsBridge.getBoolean("home_recent_hide_clean_up"));
        initHook(RemoveIcon.INSTANCE, PrefsBridge.getBoolean("home_recent_remove_icon"));
        initHook(RecentText.INSTANCE, !Objects.equals(PrefsBridge.getString("home_recent_text", ""), ""));
        initHook(RecentResource.INSTANCE, PrefsBridge.getInt("task_view_corners", 20) != 20 ||
            PrefsBridge.getInt("task_view_header_height", 40) != 40);
        initHook(AnimDurationRatio.INSTANCE, PrefsBridge.getInt("home_title_animation_speed", 100) != 100 || PrefsBridge.getInt("home_recent_animation_speed", 100) != 100);
        initHook(TaskViewHeight.INSTANCE, PrefsBridge.getInt("home_recent_task_view_height", 52) != 52);
        initHook(TaskViewHorizontal.INSTANCE, PrefsBridge.getInt("task_view_horizontal1", 100) != 100 || PrefsBridge.getInt("task_view_horizontal2", 100) != 100);
        initHook(TaskViewVertical.INSTANCE, PrefsBridge.getInt("home_recent_vertical_task_view_card_size", 100) != 100);
        initHook(TaskViewHeaderTitlePadding.INSTANCE, PrefsBridge.getBoolean("home_recent_fix_card_title_padding"));
        initHook(CardTextSize.INSTANCE, PrefsBridge.getInt("home_recent_text_size", -1) != -1);
        initHook(CardTextColor.INSTANCE, PrefsBridge.getInt("home_recent_text_color", -1) != -1);
        initHook(FreeformCardBackgroundColor.INSTANCE, PrefsBridge.getInt("home_recent_freeform_background_color", -1) != -1);
        initHook(new GuidedAccessHome(),
            PrefsBridge.getBoolean("system_framework_guided_access")
                && PrefsBridge.getBoolean("system_framework_guided_access_status"));
        // 图标
        initHook(new IconSize(), PrefsBridge.getBoolean("home_title_icon_size_enable"));
        initHook(BigIconCorner.INSTANCE, PrefsBridge.getBoolean("home_title_big_icon_corner"));
        initHook(DisableHideApp.INSTANCE, PrefsBridge.getBoolean("home_title_disable_hide_file") || PrefsBridge.getBoolean("home_title_disable_hide_google"));
        initHook(new FakeNonDefaultIcon(), PrefsBridge.getBoolean("home_title_fake_non_default_icon"));
        initHook(new DownloadAnimation(), PrefsBridge.getBoolean("home_title_download_animation"));
        initHook(new EnableIconMonoChrome(), PrefsBridge.getBoolean("home_other_icon_mono_chrome"));
        initHook(EnableIconMonetColor.INSTANCE, PrefsBridge.getBoolean("home_other_icon_monet_color"));
        initHook(new IconMessageColorCustom(), PrefsBridge.getBoolean("home_title_notif_color"));

        // 标题
        initHook(new IconTitleCustomization(), PrefsBridge.getBoolean("home_title_title_icontitlecustomization_onoff"));
        initHook(new HideNewInstallIndicator(), PrefsBridge.getBoolean("home_title_title_new_install"));
        // initHook(new TitleMarquee(), PrefsBridge.getBoolean("home_title_title_marquee"));
        initHook(new TitleFontSize(), PrefsBridge.getInt("home_title_font_size", 12) != 12 || PrefsBridge.getInt("home_drawer_title_font_size", 12) != 12);
        initHook(IconTitleColor.INSTANCE, PrefsBridge.getInt("home_title_title_color", -1) != -1);

        // 文件夹
        initHook(new BigFolderItemMaxCount(), PrefsBridge.getBoolean("home_big_folder_item_max_count"));
        initHook(FolderAutoClose.INSTANCE, PrefsBridge.getBoolean("home_folder_auto_close"));
        // 待修复
        // initHook(new FolderShade(), PrefsBridge.getStringAsInt("home_folder_shade", 1) > 0);

        // 小部件
        initHook(new AllWidgetAnimation(), PrefsBridge.getBoolean("home_widget_all_widget_animation"));
        initHook(AlwaysShowMiuiWidget.INSTANCE, PrefsBridge.getBoolean("home_widget_show_miui_widget"));
        initHook(AllowMoveAllWidgetToMinus.INSTANCE, PrefsBridge.getBoolean("home_widget_allow_moved_to_minus_one_screen"));

        // 其他
        initHook(new FreeformShortcutMenu(), (PrefsBridge.getBoolean("home_other_freeform_shortcut_menu") || (PrefsBridge.getBoolean("home_other_tasks_shortcut_menu"))));
        initHook(new AllowShareApk(), PrefsBridge.getBoolean("home_other_allow_share_apk"));
        initHook(ShortcutItemCount.INSTANCE, PrefsBridge.getBoolean("home_other_shortcut_remove_restrictions"));

        initHook(SetDeviceLevel.INSTANCE, PrefsBridge.getBoolean("home_other_high_models"));
        initHook(new HideReportText(), PrefsBridge.getBoolean("home_title_hide_report_text"));
        initHook(new InfiniteScroll(), PrefsBridge.getBoolean("home_other_infinite_scroll"));
        initHook(new DisablePrestart(), PrefsBridge.getBoolean("home_other_disable_prestart"));
        initHook(new HomeMode(), PrefsBridge.getStringAsInt("home_other_home_mode", 0) > 0);
        initHook(ShowAllHideApp.INSTANCE, true); // 桌面快捷方式管理
    }
}
