/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once
#include "home_folder_auto_close.h"
#include "home_object_scale.h"
#include "home_back_gesture.h"
#include "home_gestures_os4.h"

#include "home_layout_knobs.h"
#include "home_dock_horizontal.h"
#include "home_infinite_scroll_config.h"
#include "home_recent_config.h"
#include "home_drawer_config.h"
#include "home_policy_config.h"
#include "home_title_custom.h"
#include "home_dock_title.h"
#include "home_folder_layout.h"
#include "home_recents_haptic_protocol.h"
#include "home_dock_config.h"
#include "home_recent_cards_filter.h"

#include <array>

namespace home_layout {

constexpr int32_t kTitleColorCapability = 1024;
constexpr int32_t kTitleColorMagic = 0x48435443; // HCTC
constexpr int32_t kIconPercentCapability = 2048;
constexpr int32_t kIconPercentMagic = 0x48434950; // HCIP

/* One knob's requested state, in logical pixels (dp) - the launcher's own unit. */
struct KnobConfig {
    bool enabled = false;
    int delta_dp = 0;

    bool operator==(const KnobConfig &other) const = default;
};

/*
 * The features that are planned as code patches rather than redirected accessors. Every value here
 * is a setting; the addresses are located at run time from the launcher image's symbol table, so
 * nothing about this struct can go stale with an OTA.
 */
struct TweaksConfig {
    bool folder_enabled = false;
    int folder_cols = 5;
    bool pad_enabled = false;
    int pad_major = 8;
    int pad_minor = 5;
    bool fold_enabled = false;
    int fold_major = 8;
    int fold_minor = 5;
    bool icon_scale_enabled = false;
    // Neutral render multiplier, matching the settings page and blob default.
    int icon_scale_code = 0x70;
    bool recents_hide_clear = false;
    bool recents_no_clear = false;
    /* Two fully independent animation families, each with its own gate and duration ratio
     * (30..200 percent, 100 = identity): open feeds the gear-derived launcher speed factor
     * (app open/close), recents feeds the Rust ratio (recents, gestures, blur, wallpaper). */
    bool animation_open_enabled = false;
    int animation_open_rate_percent = 100;
    bool animation_recents_enabled = false;
    int animation_recents_rate_percent = 100;
    bool hotseat_unlimited = false;
    // HCL4 extension. Zero preserves the old encoded multiplier, including
    // when consuming a snapshot that predates percentage support.
    int icon_scale_percent = 0;
};

// In the slider range the legacy codes advance in 1/32 steps below 1.0
// and 1/16 above it. No integer percentage in this range is a midpoint.
// Verify the old field as well, so the two representations cannot disagree.
inline constexpr bool icon_percent_matches(int percent, int code) {
    if (percent < 60 || percent > 140) return false;
    const int steps = percent < 100 ? 32 : 16;
    return code == (percent < 100 ? 0x50 : 0x60) + (percent * steps + 50) / 100;
}

template<class Read>
bool read_icon_percent(Read read, int enabled, int code, int& percent) {
    int32_t magic = 0, value = 0;
    if ((enabled != 0 && enabled != 1) || code < 0 || code > 255
        || !read(magic) || magic != kIconPercentMagic || !read(value)
        || (value != 0 && (!enabled || !icon_percent_matches(value, code)))) return false;
    percent = value;
    return true;
}

inline double icon_render_factor(const TweaksConfig& tweaks, double legacy) {
    if (!tweaks.icon_scale_enabled) return 1.0;
    return icon_percent_matches(tweaks.icon_scale_percent, tweaks.icon_scale_code)
        ? tweaks.icon_scale_percent / 100.0 : legacy;
}

inline bool operator==(const TweaksConfig &a, const TweaksConfig &b) {
    return a.folder_enabled == b.folder_enabled && a.folder_cols == b.folder_cols
        && a.pad_enabled == b.pad_enabled && a.pad_major == b.pad_major
        && a.pad_minor == b.pad_minor && a.fold_enabled == b.fold_enabled
        && a.fold_major == b.fold_major && a.fold_minor == b.fold_minor
        && a.icon_scale_enabled == b.icon_scale_enabled
        && a.icon_scale_code == b.icon_scale_code
        && a.icon_scale_percent == b.icon_scale_percent
        && a.recents_hide_clear == b.recents_hide_clear
        && a.recents_no_clear == b.recents_no_clear
        && a.animation_open_enabled == b.animation_open_enabled
        && a.animation_open_rate_percent == b.animation_open_rate_percent
        && a.animation_recents_enabled == b.animation_recents_enabled
        && a.animation_recents_rate_percent == b.animation_recents_rate_percent
        && a.hotseat_unlimited == b.hotseat_unlimited;
}

struct Config {
    bool grid_enabled = false;
    int cell_x = 0;
    int cell_y = 0;
    /*
     * One row per HC_LAYOUT_KNOBS entry, in that order. Deltas are in PIXELS:
     * the settings pages store dp and system_server owns the default display's
     * density, so the launcher-side trampolines never need a density of their own.
     * A zero delta is a knob's neutral point (its settings-page default), which is
     * what keeps an untouched slider from changing anything.
     */
    std::array<KnobConfig, HC_LAYOUT_KNOB_COUNT> knobs{};
    TweaksConfig tweaks{};
    FolderLayoutConfig folder{};
    ObjectScales object_scales{};
    RecentConfig recent{};
    int title_desktop_sp = 12;
    int title_drawer_sp = 12;
    int title_color = -1;
    bool title_force_white = false;
    bool title_hide_new_install = false;
    bool dock_show_title = false;
    bool drawer_hide_search = false;
    int dock_horizontal = 0;
    bool infinite_scroll = false;
    uint64_t policies = 0;
    bool widget_allow_move = false;
    BackGestureConfig back_gesture{};
    home_gestures::Config gestures{};
    bool folder_auto_close = false;
    std::vector<home_title::CustomTitle> title_custom_labels;
    // Live local publication only; a disk bootstrap must not authorize actions
    // or task filtering. These fields are absent from the disk serializer.
    haptic::Profile local_haptic{};
    home_dock::Config local_dock{};
    cards::Snapshot local_recent_cards;
    uint64_t local_cards_generation=0;
};

bool local_haptic_profile(haptic::Profile& result);
bool local_dock_config(home_dock::Config& result);
cards::Snapshot local_recent_cards();
bool inspect_local_recent_cards(cards::Snapshot& result);
bool commit_local_recent_cards(std::span<void*> groups,const cards::Plan& plan,
    void (*drop)(void*),size_t& kept);

/** Loader callback: nonblocking cache-only bootstrap, never Binder/dlsym.
 * False means unavailable/busy, not an authoritative disabled snapshot. */
bool query_bootstrap_config(Config &result);

enum class ConfigQuery { current, on_change, startup_live };
/** Worker only. A startup_live miss reserves bootstrap for a bounded retry.
 * The caller must finish with a current query if the live attempts fail. */
bool query_config(Config &result, ConfigQuery mode = ConfigQuery::current);
// The layout worker owns registration. Zero means retain compatibility polling.
void refresh_config_observer();
uint64_t config_observer_revision();
bool wait_for_config_event(long milliseconds);

} // namespace home_layout
