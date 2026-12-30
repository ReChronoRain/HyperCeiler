package com.sevtinge.hyperceiler.model.data;

import java.util.LinkedHashSet;
import java.util.Set;

/** 三种系统菜单的主用户选择兼容。分身与其他用户的设置独立保留。 */
public final class MenuSelection {
    private MenuSelection() {}

    private static boolean isMenu(String key) {
        return "prefs_key_system_framework_clean_open_apps".equals(key)
            || "prefs_key_system_framework_clean_share_apps".equals(key)
            || "prefs_key_system_framework_clean_process_text_apps".equals(key);
    }

    /** 只做显示映射。仅遇到旧式主用户记录时复制一次，避免为列表中每个应用拼接后缀。 */
    public static Set<String> forDisplay(String key, Set<String> saved) {
        if (!isMenu(key)) return saved;
        Set<String> visible = null;
        for (String value : saved) {
            if (value == null || value.length() <= 2 || !value.endsWith("|0")) continue;
            if (visible == null) visible = new LinkedHashSet<>(saved);
            visible.add(value.substring(0, value.length() - 2));
        }
        return visible == null ? saved : visible;
    }

    /** 只更新点击的包。撤选时同时清掉两种主用户写法，避免界面已取消而系统仍过滤。 */
    public static Set<String> updated(String key, Set<String> saved, String pkg, boolean checked) {
        Set<String> result = new LinkedHashSet<>(saved);
        if (isMenu(key)) result.remove(pkg + "|0");
        if (checked) {
            result.add(pkg);
        } else {
            result.remove(pkg);
        }
        return result;
    }
}
