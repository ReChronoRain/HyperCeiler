package com.sevtinge.hyperceiler.hooker.home;

import com.sevtinge.hyperceiler.core.R;

/** 让桌面搜索索引与四代的动态设置入口保持一致。 */
public final class HomeOS4EntryVisibility {
    static final String PORTRAIT_REVERSE = "prefs_key_home_other_portrait_reverse";

    private HomeOS4EntryVisibility() {}

    /** 旧桌面有同名开关，不能受新版页面的显示条件影响。 */
    public static boolean isNewPortraitReverse(int xml, String key) {
        return xml == R.xml.home_other_new && PORTRAIT_REVERSE.equals(key);
    }

    /** 这五项原来在四代桌面移除。已确认不适用时，页面会恢复只读说明，搜索也要能找到。 */
    public static int readOnlyPage(String key) {
        if (key == null) return 0;
        return switch (key) {
            case "prefs_key_home_dock_bg_all_app", "prefs_key_home_dock_hide_dock",
                "prefs_key_home_dock_slide_up_only_show_dock" -> R.xml.home_dock;
            case "prefs_key_home_drawer_blur" -> R.xml.home_drawer;
            case "prefs_key_home_recent_unlock_pin" -> R.xml.home_recent;
            default -> 0;
        };
    }

    public static boolean isHidden(int xml, String key, boolean xmlHidden, boolean os4) {
        if (key == null) return xmlHidden;
        if (isNewPortraitReverse(xml, key)) return !os4;
        if (!os4) {
            // These controls are only made visible by the OS4 settings pages.
            if (xml == R.xml.home_layout && ("prefs_key_home_layout_hotseats_margin_horizontal_enable".equals(key)
                || "prefs_key_home_layout_hotseats_margin_horizontal".equals(key))) return true;
            if (xml == R.xml.home_drawer && "prefs_key_home_drawer_hide_search".equals(key)) return true;
            if (xml == R.xml.home_title_new && "prefs_key_home_title_title_color_enable".equals(key)) return true;
            if (xml == R.xml.home_recent && ("prefs_key_home_recent_hide_text".equals(key)
                || "prefs_key_home_recent_card_haptic".equals(key)
                || "prefs_key_home_recent_card_close_haptic".equals(key)
                || "prefs_key_home_recent_card_haptic_strength".equals(key)
                || "home_recent_haptic_effects".equals(key))) return true;
            return xmlHidden;
        }
        // 索引只保留来源正确的条目，搜索时再按当前组件决定是否展示只读说明。
        if (xml != 0 && readOnlyPage(key) == xml) return false;
        if (xml == R.xml.home_title_new) {
            if ("prefs_key_home_title_icon_size_enable".equals(key)
                || "prefs_key_home_title_icon_size".equals(key)) return true;
            if ("prefs_key_home_layout_icon_scale_enable".equals(key)
                || "prefs_key_home_layout_icon_scale".equals(key)
                || "prefs_key_home_layout_small_folder_scale_enable".equals(key)
                || "prefs_key_home_layout_small_folder_scale".equals(key)
                || "prefs_key_home_layout_big_folder_scale_enable".equals(key)
                || "prefs_key_home_layout_big_folder_scale".equals(key)
                || "prefs_key_home_layout_medium_folder_horizontal_scale_enable".equals(key)
                || "prefs_key_home_layout_medium_folder_horizontal_scale".equals(key)
                || "prefs_key_home_layout_medium_folder_vertical_scale_enable".equals(key)
                || "prefs_key_home_layout_medium_folder_vertical_scale".equals(key)
                || "prefs_key_home_layout_widget_scale_enable".equals(key)
                || "prefs_key_home_layout_widget_scale".equals(key)) return false;
        } else if (xml == R.xml.home_layout) {
            // HomeLayoutSettings removes this entire category on OS4. Its
            // children are still present in the XML read by the search index.
            if ("prefs_key_home_layout_searchbar_title".equals(key)
                || "prefs_key_home_layout_searchbar_width_enable".equals(key)
                || "prefs_key_home_layout_searchbar_width".equals(key)
                || "prefs_key_home_layout_searchbar_margin_bottom_enable".equals(key)
                || "prefs_key_home_layout_searchbar_margin_bottom".equals(key)
                || "prefs_key_home_layout_icon_scale_enable".equals(key)
                || "prefs_key_home_layout_icon_scale".equals(key)
                || "prefs_key_home_layout_recents_hide_clear".equals(key)
                || "prefs_key_home_layout_recents_no_clear".equals(key)) return true;
        } else if (xml == R.xml.home_dock) {
            if ("prefs_key_home_dock_bg_custom".equals(key)) return true;
        } else if (xml == R.xml.home_recent) {
            if ("prefs_key_home_recent_hide_clean_up".equals(key)
                || "prefs_key_always_show_clean_up".equals(key)) return true;
            if ("prefs_key_home_recent_clear_action_os4".equals(key)) return false;
        }
        return xmlHidden;
    }
}
