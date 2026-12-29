package com.sevtinge.hyperceiler.hooker.home;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;

import com.sevtinge.hyperceiler.core.R;

import java.util.Set;

/** UI-only adaptation status: never reset preferences or replace their original descriptions. */
public final class HomeOS4AdaptationGate {
    private static final Set<String> ADAPTED_TITLE_KEYS = Set.of(
        "prefs_key_home_layout_icon_scale_enable", "prefs_key_home_layout_icon_scale",
        "prefs_key_home_layout_small_folder_scale_enable",
        "prefs_key_home_layout_small_folder_scale",
        "prefs_key_home_layout_big_folder_scale_enable",
        "prefs_key_home_layout_big_folder_scale",
        "prefs_key_home_layout_medium_folder_horizontal_scale_enable","prefs_key_home_layout_medium_folder_horizontal_scale","prefs_key_home_layout_medium_folder_vertical_scale_enable","prefs_key_home_layout_medium_folder_vertical_scale",
        "prefs_key_home_layout_widget_scale_enable",
        "prefs_key_home_layout_widget_scale",

        "prefs_key_home_title_title_icontitlecustomization_onoff",
        "prefs_key_home_title_title_icontitlecustomization",
        "prefs_key_home_title_title_new_install", "prefs_key_home_title_title_color", "prefs_key_home_title_title_color_enable",
        "prefs_key_home_title_font_size", "prefs_key_home_drawer_title_font_size");
    // Keep the OS4 clear-button implementation and the framework-backed home-mode setting.
    private static final Set<String> ADAPTED_RECENT_KEYS = Set.of(
        "prefs_key_home_recent_card_haptic", "prefs_key_home_recent_card_close_haptic", "prefs_key_home_recent_card_haptic_type",
        "prefs_key_home_recent_card_haptic_strength",
        "prefs_key_home_recent_card_haptic_custom", "prefs_key_home_recent_card_haptic_effect_id", "home_recent_haptic_effects", "prefs_key_home_recent_modify_animation",
        "prefs_key_home_recent_remove_icon", "prefs_key_home_recent_hide_text",
        "prefs_key_home_recent_hide_card",
        "prefs_key_home_recent_hide_status_bar_in_task_view",
        "prefs_key_home_recent_clear_action_os4", "prefs_key_task_view_corners",
        "prefs_key_task_view_header_height", "prefs_key_task_view_header_horizontal_offset",
        "prefs_key_home_recent_animation_speed", "prefs_key_home_recent_task_view_height",
        "prefs_key_task_view_horizontal1", "prefs_key_task_view_horizontal2",
        "prefs_key_home_recent_vertical_task_view_card_size", "prefs_key_home_recent_text_size",
        "prefs_key_home_recent_text_color", "prefs_key_home_recent_freeform_background_color");
    private static final Set<String> ADAPTED_OTHER_KEYS = Set.of(
        "prefs_key_home_other_portrait_reverse",
        "prefs_key_home_folder_auto_close", "prefs_key_home_other_home_mode", "prefs_key_home_widget_allow_moved_to_minus_one_screen",
        "prefs_key_home_other_all_hide_app_activity",
        "prefs_key_home_other_shortcut_remove_restrictions", "prefs_key_home_other_allow_share_apk", "prefs_key_home_other_tasks_shortcut_menu", "prefs_key_home_other_freeform_shortcut_menu",
        "prefs_key_home_other_disable_prestart", "prefs_key_home_other_infinite_scroll", "prefs_key_home_title_hide_report_text");

    // Keep the UI in sync with the verified OS4 native workspace/quick-switch paths.
    private static final Set<String> ADAPTED_GESTURE_KEYS = Set.of(
        "prefs_key_home_gesture_enable", "prefs_key_home_navigation_quick_back",
        "prefs_key_home_gesture_double_tap", "prefs_key_home_gesture_shake",
        "prefs_key_home_navigation_assist_left_slide", "prefs_key_home_navigation_assist_right_slide",
        "prefs_key_home_gesture_line_long_press", "prefs_key_home_gesture_line_double_click",
        "prefs_key_home_gesture_up_swipe", "prefs_key_home_gesture_down_swipe",
        "prefs_key_home_gesture_up_swipe2", "prefs_key_home_gesture_down_swipe2",
        "prefs_key_home_navigation_back_area_height", "prefs_key_home_navigation_back_area_width");

    private HomeOS4AdaptationGate() {}

    /**
     * 四代手机和平板都注册了反向竖屏，但只处理原厂桌面的指定活动。
     * 已确认方向请求可清除，实际旋转还取决于传感器和系统策略，不能据此认定已通过。
     * 仅进入该页或搜索命中该项时查询一个组件，不扫描应用列表，也不读取旋转设置。
     */
    public static boolean hasPortraitReverseTarget(Context context) {
        try {
            ComponentName launcher = new ComponentName("com.miui.home", "com.miui.home.launcher.Launcher");
            var info = context.getPackageManager().getActivityInfo(launcher, 0);
            return info.enabled && info.applicationInfo != null && info.applicationInfo.enabled
                && (info.applicationInfo.flags & ApplicationInfo.FLAG_SUSPENDED) == 0;
        } catch (PackageManager.NameNotFoundException | SecurityException ignored) {
            return false;
        }
    }

    public static void apply(PreferenceGroup screen, int xml) {
        if (!isHyperOSVersion(4f)) return;
        HomeOS4FrameworkLabel.apply(screen);
        if (xml == R.xml.home_title_new) {
            disableLeaves(screen, ADAPTED_TITLE_KEYS);
        } else if (xml == R.xml.home_recent) {
            disableLeaves(screen, ADAPTED_RECENT_KEYS);
        } else if (xml == R.xml.home_other_new) {
            Preference reverse = screen.findPreference(HomeOS4EntryVisibility.PORTRAIT_REVERSE);
            if (reverse != null) reverse.setVisible(hasPortraitReverseTarget(screen.getContext()));
            disableLeaves(screen, ADAPTED_OTHER_KEYS);
        } else if (xml == R.xml.home_gesture) {
            disableLeaves(screen, ADAPTED_GESTURE_KEYS);
        } else if (xml == R.xml.home_drawer) {
            disableLeaves(screen, Set.of("prefs_key_home_drawer_hide_search"));
        }
    }

    private static void disableLeaves(PreferenceGroup group, Set<String> adaptedKeys) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            if (preference instanceof PreferenceGroup child) {
                disableLeaves(child, adaptedKeys);
            } else {
                String key = preference.getKey();
                // Gate features, not widget classes: sliders, lists, colors and entries count too.
                // Leave recommendations/categories and adapted controls' dependency state alone.
                if (key != null && !key.isEmpty() && !adaptedKeys.contains(key)) {
                    preference.setEnabled(false);
                }
            }
        }
    }
}
