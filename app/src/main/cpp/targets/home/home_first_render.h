// SPDX-License-Identifier: AGPL-3.0-or-later
#pragma once
#include "home_first_render_cost.h"
#include <algorithm>
#include <chrono>
#include <cstddef>
#include <span>
#include <type_traits>

namespace home_layout {
// Attribute only validated, independently installed groups. The clock stops
// before publication, even when a group is declined by the installer.
struct EarlyGroupCost : first_render::Cost {
    first_render::Cost maps;
};
struct EarlyInstallCost {
    EarlyGroupCost workspace, dock, bottom, icons, folders;
};

// Slot callbacks have no context argument. Keep this pointer local to the
// installing thread and restore it before publication, even on a refusal.
inline thread_local first_render::Cost* early_mapping_cost = nullptr;

template<class Ensure>
bool measure_early_install(Ensure& ensure, std::span<const std::size_t> slots,
                           EarlyGroupCost* sample) {
    if (!sample) return ensure(slots);
    struct Restore {
        first_render::Cost* previous;
        ~Restore() { early_mapping_cost = previous; }
    } restore{early_mapping_cost};
    first_render::Measure timer(sample);
    early_mapping_cost = &sample->maps;
    return ensure(slots);
}

// Only borrow the exact entry opened by this first-render attempt. Runtime
// discovery after that attempt must read its own container as before.
template<class Entry, class Image>
bool same_first_render_image(const Entry& entry, const Image& image) {
    return entry.view_end > entry.view_begin && entry.view_begin == image.view_begin
        && entry.view_end == image.view_end && entry.load_base == image.load_base
        && entry.path == image.path && entry.bytes.size() == entry.view_end - entry.view_begin;
}

struct FirstRenderInsets {
    bool workspace = false;
    bool dock_horizontal = false;
    bool dock_bottom = false;
    constexpr explicit operator bool() const { return workspace || dock_horizontal || dock_bottom; }

    // A requested pair that could not bind must not be mistaken for an idle
    // control. Reject gaps, partial prefixes and unexpected grid slots.
    constexpr bool matches(std::size_t workspace_end, std::size_t dock_end,
                           std::size_t margin_end) const {
        const std::size_t w = workspace ? 2 : 0;
        const std::size_t d = w + (dock_horizontal ? 2 : 0);
        return workspace_end == w && dock_end == (dock_horizontal ? d : 0)
            && margin_end == (dock_bottom ? d + 1 : 0);
    }
};

// A nonzero horizontal offset is a request in its own right. Conversely the
// 70 dp bottom setting has a zero delta and must use its explicit enable bit.
template<class Config>
inline FirstRenderInsets requested_insets(const Config& config) {
    const auto& k = config.knobs;
    return {k[2].enabled || k[3].enabled || k[4].enabled,
            config.dock_horizontal != 0, k[0].enabled};
}

// Narrow first-render paths defer the optional folder and grid scans.
template<class Config>
inline bool needs_general_layout(const Config& config) {
    const auto& t = config.tweaks;
    return config.grid_enabled || t.hotseat_unlimited
        || t.folder_enabled || t.pad_enabled || t.fold_enabled
        || config.drawer_hide_search || config.dock_show_title || !config.title_custom_labels.empty()
        || config.folder_auto_close || config.folder.full_width || config.folder.title_center
        || config.folder.padding_enabled;
}

enum class EarlyScale { none, widget, icon, icon_and_widget, with_folders };

inline constexpr bool early_icons(EarlyScale scale) {
    return scale == EarlyScale::icon || scale == EarlyScale::icon_and_widget;
}

inline constexpr bool early_widgets(EarlyScale scale) {
    return scale == EarlyScale::widget || scale == EarlyScale::icon_and_widget;
}

// Discovery can find icon sites even on a desktop using stock sizes.
// Do not install those sites just because the worker found them. A disabled
// preference must still leave existing ownership and pending cleanup visible.
template<class Slots, class Order, class Pending>
inline std::size_t append_icon_slots(const Slots& slots, Order& order, std::size_t first,
                                     std::size_t count, bool requested, Pending pending) {
    const auto before = order.size();
    for (std::size_t i = first; i < first + count; ++i) {
        const auto& slot = slots[i];
        if (!slot.address || (!requested && !slot.registered && !slot.backend_owned && !pending(slot)))
            continue;
        if (std::find(order.begin(), order.end(), i) == order.end()) order.push_back(i);
    }
    return order.size() - before;
}

// Both icon dimensions and widget observers can cache stock children.
// Folder + widget plans already use the full scan. They can retain the
// workspace and hotseat prefix while publishing sizes before animations.
template<class Config>
inline EarlyScale first_render_scale(const Config& config) {
    const auto& t = config.tweaks;
    const bool widget = config.object_scales[2].enabled;
    const bool folders = config.object_scales[0].enabled || config.object_scales[1].enabled;
    const bool allow_insets = widget && folders;
    if ((!widget && !t.icon_scale_enabled)
        || (!allow_insets && config.dock_horizontal) || config.widget_allow_move
        || needs_general_layout(config) || t.recents_hide_clear || t.recents_no_clear
        || t.animation_open_enabled || t.animation_recents_enabled) return EarlyScale::none;
    for (std::size_t i = 0; i < config.knobs.size(); ++i)
        if (config.knobs[i].enabled && (!allow_insets || i == 1 || i > 4)) return EarlyScale::none;
    for (std::size_t i = 3; i < config.object_scales.size(); ++i)
        if (config.object_scales[i].enabled) return EarlyScale::none;
    // Small/large folders require the general discovery pass. When combined
    // with widgets, schedule it early even when icons retain the stock size.
    if (folders) return widget ? EarlyScale::with_folders : EarlyScale::none;
    if (!t.icon_scale_enabled) return EarlyScale::widget;
    return widget ? EarlyScale::icon_and_widget : EarlyScale::icon;
}

// Workspace delegates and the hotseat cache their first layout independently.
// Defer optional widget/icon scans only when no other first-frame feature
// needs them. An empty plan selects the existing general discovery path.
template<class Config>
inline FirstRenderInsets inset_only_first_render(const Config& config) {
    const auto plan = requested_insets(config);
    if (!plan || config.tweaks.icon_scale_enabled || needs_general_layout(config)) return {};
    for (std::size_t i = 1; i < config.knobs.size(); ++i)
        if ((i == 1 || i > 4) && config.knobs[i].enabled) return {};
    for (const auto& scale : config.object_scales)
        if (scale.enabled) return {};
    return plan;
}

// Publishing to the layout engine can wait on the initial Rust inventory.
// Move the existing bounded retry ahead of that wait only when the engine
// has no first-use changes of its own. Always publish exactly once.
template<class Config, class Push, class Retry>
inline void publish_during_discovery(const Config& config, Push push, Retry retry) {
    const auto& tweaks = config.tweaks;
    const bool retry_first = (inset_only_first_render(config) || first_render_scale(config) != EarlyScale::none)
        && !tweaks.recents_hide_clear && !tweaks.recents_no_clear
        && !tweaks.animation_open_enabled && !tweaks.animation_recents_enabled;
    if (retry_first) retry();
    push();
    if (!retry_first) retry();
}

// A cold OS4 runtime inventory can finish hundreds of milliseconds after
// discovery. Only the layout worker may wait once for the current owner.
// Never wait on the loader or start a second installation on timeout.
enum class GuardStatus { blocked, installing, published };
inline constexpr std::chrono::milliseconds kGuardJoinBudget{400};

template<class Read, class Wait>
bool await_existing_guard(bool worker, Read read, Wait wait) {
    if (!worker || read() == GuardStatus::blocked) return false;
    // Publication can precede the owner's unlock. Recheck under the lock
    // because the current generation may have been retired in the meantime.
    return wait(kGuardJoinBudget) && read() == GuardStatus::published;
}

// Keep an existing first-render record intact, especially after a partially
// completed installation. The original descriptor must still match exactly.
template<class Slot>
bool prepare_layout_slot(Slot& slot, const Slot& wanted, bool pending) {
    if (!wanted.address || pending) return false;
    if (slot.address == 0) {
        if (slot.backend_owned || slot.registered || slot.patch_known) return false;
        slot = wanted;
        return true;
    }
    return slot.address == wanted.address && slot.source == wanted.source &&
           slot.replacement == wanted.replacement && slot.original == wanted.original &&
           slot.original_words == wanted.original_words;
}

// Desktop and dock dimensions are cached independently of the install progress
// overlay. Only split a complete, validated plan. A missing or extra dependency
// keeps the original single batch, including its ordering.
template<class Ensure, class PublishIcons, class PublishWidgets, class PublishFolders>
bool install_scale_order(std::span<const std::size_t> order,
                         bool with_icons, std::size_t icon, std::size_t progress, std::size_t widget,
                         std::size_t builders, std::span<const std::size_t> folders,
                         std::span<const std::size_t> tail, Ensure ensure, PublishIcons publish_icons,
                         PublishWidgets publish_widgets, PublishFolders publish_folders,
                         FirstRenderInsets installed = {}, std::span<const std::size_t> titles = {},
                         EarlyInstallCost* cost = nullptr) {
    if (!with_icons && folders.empty()) return ensure(order);
    const auto complete = order;
    if (!titles.empty()) {
        if (titles.size() != 2 || order.size() <= titles.size() ||
            !std::equal(titles.begin(), titles.end(), order.last(titles.size()).begin()))
            return ensure(complete);
        order = order.first(order.size() - titles.size());
    }
    // The caller supplies the complete idle tail (dock pair, bottom margin).
    // Remove only controls already installed in the verified prefix.
    constexpr std::size_t dimensions = 4, actions = 5 + 2;
    if (!folders.empty() || !tail.empty() || installed) {
        if (folders.size() != dimensions + actions || tail.size() != 3) return ensure(complete);
        if (installed.dock_horizontal) tail = tail.subspan(2);
        if (installed.dock_bottom) tail = tail.first(tail.size() - 1);
    }
    const std::size_t icons = with_icons ? 6 : 0, overlays = with_icons ? 4 : 0;
    const auto prefix = icons + overlays;
    const auto fixed = prefix + folders.size() + tail.size();
    if (!builders || order.size() <= fixed || order.size() - fixed != builders)
        return ensure(complete);
    const auto widget_start = prefix + folders.size();
    auto sequence = [&](std::size_t start, std::size_t base, std::size_t count) {
        for (std::size_t i = 0; i < count; ++i)
            if (order[start + i] != base + i) return false;
        return true;
    };
    if (!sequence(0, icon, icons) || !sequence(icons, progress, overlays) ||
        !std::equal(folders.begin(), folders.end(), order.begin() + prefix) ||
        !sequence(widget_start, widget, builders) ||
        !std::equal(tail.begin(), tail.end(), order.begin() + widget_start + builders))
        return ensure(complete);

    // The recognized folder plan has two span entries, closed size and
    // icon dimensions. Animation (5) and app return (2) are published only
    // by the final pass. Validate every segment before any early publication.
    if (with_icons) {
        if (!measure_early_install(ensure, order.first(icons), cost ? &cost->icons : nullptr))
            return false;
        publish_icons();
    }
    if (!folders.empty()) {
        if (!measure_early_install(ensure, order.subspan(prefix, dimensions),
                                   cost ? &cost->folders : nullptr)) return false;
        publish_folders();
    }
    if (!ensure(order.subspan(widget_start, builders))) return false;
    publish_widgets();
    if (!folders.empty() && !ensure(order.subspan(prefix + dimensions, actions))) return false;
    if (with_icons && !ensure(order.subspan(icons, overlays))) return false;
    if (!tail.empty() && !ensure(order.last(tail.size()))) return false;
    return titles.empty() || ensure(complete.last(titles.size()));
}

// Caller validates the complete order first. Grid persistence is mandatory.
// A clean refusal of an optional group must not suppress unrelated
// first-frame controls. Never advance past an unsettled installation.
template<class Ensure, class Publish, class Settled, class Finish = std::nullptr_t>
bool install_first_order(std::span<const std::size_t> slots, std::size_t workspace_end,
                         std::size_t dock_end, Ensure ensure, Publish publish, Settled settled,
                         std::size_t margin_end = 0, bool margin_first = false,
                         Finish finish = nullptr, EarlyInstallCost* cost = nullptr) {
    struct Group { std::size_t end, width; };
    Group groups[]={{workspace_end,2},{dock_end,2},{margin_end,1}};
    std::size_t prefix=0, last=0;
    for (auto [end,width] : groups) {
        if (!end) continue;
        if (end<width || end>slots.size() || (last && end-width!=last)) return false;
        if (!last) prefix=end-width;
        last=end;
    }
    auto remainder = [&](auto part) {
        if constexpr (std::is_same_v<Finish, std::nullptr_t>) return ensure(part);
        else return finish(part);
    };
    if (!last) return remainder(slots);
    if (prefix && !ensure(slots.first(prefix))) return false;
    // Hotseat initialization caches the total margin before either delegate
    // lays out its cells. Change dispatch order only after validating all
    // ranges and installing the mandatory prefix. Keep both pairs intact.
    if (margin_first && margin_end) std::rotate(groups, groups + 2, groups + 3);
    bool ready = true;
    for (auto [end,width] : groups) {
        if (!end) continue;
        const auto group = slots.subspan(end - width, width);
        EarlyGroupCost* sample = nullptr;
        if (cost) sample = end == margin_end ? &cost->bottom :
                           end == dock_end ? &cost->dock : &cost->workspace;
        if (measure_early_install(ensure, group, sample)) publish(group);
        else {
            if (!settled(group)) return false;
            ready = false;
        }
    }
    const auto remaining = slots.subspan(last);
    // Use the original batch after a clean refusal or a mandatory grid prefix.
    const bool rest = remaining.empty() || (ready && !prefix ? remainder(remaining) : ensure(remaining));
    return ready && rest;
}
} // namespace home_layout
