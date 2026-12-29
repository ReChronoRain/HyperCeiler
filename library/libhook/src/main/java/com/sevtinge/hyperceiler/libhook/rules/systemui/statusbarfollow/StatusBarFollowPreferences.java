/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbarfollow;

import com.sevtinge.hyperceiler.common.BuildConfig;

/** Only a paired build can activate a recents window on both sides of the handshake. */
public final class StatusBarFollowPreferences {
    public static final boolean SHOW_SETTINGS = BuildConfig.STATUS_BAR_FOLLOW_AVAILABLE;
    public static final boolean BUILD_READY = SHOW_SETTINGS && BuildConfig.STATUS_BAR_FOLLOW_SERVER_AVAILABLE;

    public static final String GROUP = "module";
    public static final String KEY_RESTORE_STATUS_BAR_FOLLOW = "system_ui_status_bar_follow_enable";
    public static final boolean DEFAULT_RESTORE_STATUS_BAR_FOLLOW = false;
    private StatusBarFollowPreferences() { }
}
