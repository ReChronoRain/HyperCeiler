#include "nativehook/android_diagnostics.h"
/* SPDX-License-Identifier: AGPL-3.0-or-later */
#include "dock_native_layout.h"
#include "dock_native_resolver.h"
#include "dock_native_runtime.h"
#include "home_first_render.h"
#include "nativehook/got_hook_backend.h"
#include "home_runtime_guard_image.h"
#include "nativehook/hook_bank.h"
#include "nativehook/code_patch_io.h"
#include "nativehook/inline_hook_backend.h"
#include "nativehook/memory_io.h"
#include "home_recent_statusbar.h"
#include "nativehook/safe_mode.h"

#include <android/log.h>
#include <dlfcn.h>
#include <algorithm>
#include <array>
#include <atomic>
#include <cerrno>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <exception>
#include <fstream>
#include <fcntl.h>
#include <limits>
#include <mutex>
#include <optional>
#include <pthread.h>
#include <span>
#include <string>
#include <sys/mman.h>
#include <sys/uio.h>
#include <time.h>
#include <unistd.h>
#include <utility>
#include <vector>

bool prepare_dock_motion();
void activate_dock_motion();
void deactivate_dock_motion();
bool dock_motion_feature_active();
bool dock_motion_screen_active();
bool refresh_dock_screen_state();
void run_dock_motion();

extern "C" {
#define DEFINE_DOCK_MOTION_BANK(bank) \
    uint32_t dock_params_class_id_##bank = 0; \
    uint32_t dock_double_class_id_##bank = 0; \
    int32_t dock_tagged_header_offset_##bank = 0; \
    uint32_t dock_class_id_shift_##bank = 0; \
    uint32_t dock_class_id_mask_##bank = 0; \
    uint32_t dock_alpha_offset_##bank = 0; \
    uint32_t dock_scale_offset_##bank = 0; \
    uint32_t dock_surface_offset_##bank = 0; \
    uint32_t dock_recents_offset_##bank = 0; \
    uint32_t dock_double_value_offset_##bank = 0; \
    uint32_t dock_false_from_null_##bank = 0; \
    uint32_t dock_unlock_state_widget_offset_##bank = 0; \
    uint32_t dock_unlock_widget_cell_offset_##bank = 0; \
    uint32_t dock_unlock_cell_container_offset_##bank = 0; \
    uintptr_t dock_unlock_call_return_##bank = 0; \
    int64_t dock_unlock_hotseat_container_0_##bank = 0; \
    int64_t dock_unlock_hotseat_container_1_##bank = 0; \
    int64_t dock_unlock_hotseat_container_2_##bank = 0; \
    int64_t dock_unlock_hotseat_container_3_##bank = 0; \
    int64_t dock_unlock_hotseat_container_4_##bank = 0; \
    void *dock_motion_scale_original_##bank = nullptr; \
    void *dock_motion_anim_original_##bank = nullptr; \
    void *dock_motion_set_original_##bank = nullptr; \
    void *dock_motion_unlock_scale_original_##bank = nullptr;
DOCK_MOTION_BANKS(DEFINE_DOCK_MOTION_BANK)
#undef DEFINE_DOCK_MOTION_BANK

// Published by the replacement trampolines in dock_native_motion.cpp. The health
// worker reads them so a silent hook loss is visible in the log instead of looking
// exactly like an idle desktop.
extern std::atomic<uint64_t> dock_motion_entry_hits;
extern std::atomic<uint64_t> dock_motion_publish_hits;
extern std::atomic<uint64_t> dock_auto_aim_entry_hits;
extern std::atomic<uint64_t> dock_auto_aim_publish_hits;
extern std::atomic<uint64_t> dock_auto_aim_receiver_bad;
extern std::atomic<uint64_t> dock_auto_aim_widget_bad;
extern std::atomic<uint64_t> dock_auto_aim_cell_bad;
extern std::atomic<uint64_t> dock_auto_aim_container_miss;
extern std::atomic<uint64_t> dock_motion_active_callbacks;
extern std::atomic<uint32_t> dock_motion_subscribed;
}

// Translation-unit boundary for the layout host. Registration and readiness
// are one operation under the guard lock, so a concurrent guard maintenance
// pass cannot revoke the guard between the check and the page registration.
bool home_madvise_protect_range(uintptr_t address, size_t bytes, bool first_render);

namespace {
constexpr char kTag[] = "HyperCeiler.DockNative";
// Defined after the maintenance loop; the loop calls it once per pass.
void maybe_install_madvise_guard();
constexpr size_t kTargetCount = 3;
constexpr size_t kPatchBytes = 4 * sizeof(uint32_t);
constexpr unsigned kInventorySettlingScans = 3;
constexpr unsigned kScanCooldownChecks = 4;

// Defined with the page-lifetime policy; used by the slot host as protect_range.
bool protect_patch_range(uintptr_t address, size_t bytes);
// Bounded retries for the page-lifetime guard before it reports unavailable.
constexpr uint32_t kMadviseGuardMaxAttempts = 8;
using Hook = int (*)(void *, void *, void **);
using Unhook = int (*)(void *);
using PatchWords = std::array<uint32_t, kPatchBytes / sizeof(uint32_t)>;
using TargetAddresses = std::array<uintptr_t, kTargetCount>;
using TargetSources = std::array<dock_motion::CodeSource, kTargetCount>;

Hook hook_function = nullptr;
Unhook unhook_function = nullptr;
std::atomic_bool started{false};
std::atomic_bool worker_alive{false};
std::atomic_bool runtime_ready{false};
std::mutex hook_mutex;
std::vector<dock_motion::ExecutableMapping> last_inventory;
// Backstop for the inventory scan: a replaced image also fails the per-slot word check, so this
// only covers a generation change that happens to leave identical bytes at the slots.
constexpr uint64_t kInventoryScanIntervalNs = 30000000000ULL;
uint64_t last_inventory_scan_ns = 0;

uint64_t monotonic_now_ns() {
    timespec now{};
    if (clock_gettime(CLOCK_MONOTONIC, &now) != 0) return 0;
    return static_cast<uint64_t>(now.tv_sec) * 1000000000ULL + static_cast<uint64_t>(now.tv_nsec);
}
unsigned settling_scans = 0;
unsigned scan_cooldown = 0;
bool capacity_reported = false;

/**
 * Counts every time a slot was refused or disarmed because its continuation pointer was
 * missing, i.e. every crash that the tail-branch guard prevented. Surfaced in the pipeline
 * heartbeat so a guarded event stays visible after logcat has rotated the one-shot line away.
 */
std::atomic<uint64_t> dock_motion_guard_events{0};

struct ResolvedInstance {
    dock_motion::Resolution resolution;
    std::vector<dock_motion::ExecutableMapping> mappings;
    TargetSources sources;
    std::array<PatchWords, kTargetCount> original_words;
    // Contract-shaped resolver output (nativehook/resolver.h): the recents points and optional
    // unlock projection point plus their evidence. `targets[i].address`
    // is verified against `original_words` before the bank is built, so the
    // contract cannot drift from the runtime's view.
    std::array<nhk::ResolvedTarget, kTargetCount> targets;
    std::optional<dock_motion::CodeSource> unlock_source;
    std::optional<PatchWords> unlock_original_words;
    std::optional<nhk::ResolvedTarget> unlock_target;
    nhk::ResolverEvidence evidence;
};

// Slot lifecycle lives in the shared NativeHookRuntime (nativehook/hook_bank.h);
// the dock only names its three targets and publishes the per-bank layout.
using HookSlot = nhk::InlineSlot<kPatchBytes / sizeof(uint32_t)>;

struct HookBank {
    size_t index;
    dock_motion::Resolution resolution;
    std::vector<dock_motion::ExecutableMapping> mappings;
    std::array<HookSlot, kTargetCount> slots;
    std::array<HookSlot, 1> unlock_slots;
    bool unlock_available = false;
};

std::vector<HookBank> hook_banks;

struct BankSymbols {
    uint32_t *params_class_id;
    uint32_t *double_class_id;
    int32_t *tagged_header_offset;
    uint32_t *class_id_shift;
    uint32_t *class_id_mask;
    uint32_t *alpha_offset;
    uint32_t *scale_offset;
    uint32_t *surface_offset;
    uint32_t *recents_offset;
    uint32_t *double_value_offset;
    uint32_t *false_from_null;
    uint32_t *unlock_state_widget_offset;
    uint32_t *unlock_widget_cell_offset;
    uint32_t *unlock_cell_container_offset;
    uintptr_t *unlock_call_return;
    std::array<int64_t *, 5> unlock_hotseat_containers;
    std::array<void *, kTargetCount> replacements;
    std::array<void **, kTargetCount> originals;
    void *unlock_replacement;
    void **unlock_original;
};

#define DOCK_BANK_SYMBOLS(bank) BankSymbols{ \
    &dock_params_class_id_##bank, &dock_double_class_id_##bank, \
    &dock_tagged_header_offset_##bank, &dock_class_id_shift_##bank, \
    &dock_class_id_mask_##bank, &dock_alpha_offset_##bank, \
    &dock_scale_offset_##bank, &dock_surface_offset_##bank, \
    &dock_recents_offset_##bank, &dock_double_value_offset_##bank, \
    &dock_false_from_null_##bank, \
    &dock_unlock_state_widget_offset_##bank, &dock_unlock_widget_cell_offset_##bank, \
    &dock_unlock_cell_container_offset_##bank, \
    &dock_unlock_call_return_##bank, \
    {&dock_unlock_hotseat_container_0_##bank, &dock_unlock_hotseat_container_1_##bank, \
     &dock_unlock_hotseat_container_2_##bank, &dock_unlock_hotseat_container_3_##bank, \
     &dock_unlock_hotseat_container_4_##bank}, \
    {reinterpret_cast<void *>(dock_motion_scale_entry_##bank), \
     reinterpret_cast<void *>(dock_motion_anim_entry_##bank), \
     reinterpret_cast<void *>(dock_motion_set_entry_##bank)}, \
    {&dock_motion_scale_original_##bank, &dock_motion_anim_original_##bank, \
     &dock_motion_set_original_##bank}, \
    reinterpret_cast<void *>(dock_motion_unlock_scale_entry_##bank), \
    &dock_motion_unlock_scale_original_##bank}

const std::array<BankSymbols, 16> kBankSymbols{{
    DOCK_BANK_SYMBOLS(0), DOCK_BANK_SYMBOLS(1), DOCK_BANK_SYMBOLS(2),
    DOCK_BANK_SYMBOLS(3), DOCK_BANK_SYMBOLS(4), DOCK_BANK_SYMBOLS(5),
    DOCK_BANK_SYMBOLS(6), DOCK_BANK_SYMBOLS(7),
    DOCK_BANK_SYMBOLS(8), DOCK_BANK_SYMBOLS(9), DOCK_BANK_SYMBOLS(10),
    DOCK_BANK_SYMBOLS(11), DOCK_BANK_SYMBOLS(12), DOCK_BANK_SYMBOLS(13),
    DOCK_BANK_SYMBOLS(14), DOCK_BANK_SYMBOLS(15),
}};
#undef DOCK_BANK_SYMBOLS

TargetAddresses addresses(const dock_motion::Resolution &resolution) {
    return {resolution.scale, resolution.animate, resolution.set};
}

TargetAddresses addresses(const HookBank &bank) {
    TargetAddresses result{};
    for (size_t i = 0; i < result.size(); ++i) result[i] = bank.slots[i].address;
    return result;
}

TargetSources sources(const HookBank &bank) {
    TargetSources result{};
    for (size_t i = 0; i < result.size(); ++i) result[i] = bank.slots[i].source;
    return result;
}

bool safe_read(uintptr_t address, std::span<std::byte> destination) {
    return nhk::safe_read(address, destination);
}

// True when every entry of `subset` is still present, verbatim, in `set`. Image
// discovery wants exactly this conservative meaning: a VMA split or merge makes
// the subset test fail, which only forfeits a match - it never asserts that
// live code disappeared.
bool mapping_subset(const std::vector<dock_motion::ExecutableMapping> &subset,
    const std::vector<dock_motion::ExecutableMapping> &set) {
    return std::ranges::all_of(subset, [&](const auto &mapping) {
        return std::ranges::find(set, mapping) != set.end();
    });
}

// ---------------------------------------------------------------------------
// AOT image discovery
//
// HYOS does not extract its launcher libraries: `libapp.so` lives uncompressed
// and page aligned inside the application APK, so the extracted library path does
// not exist and `/proc/self/maps` reports the APK path for every library that
// shares it. A name test therefore finds nothing at all, and a naive "any
// executable mapping of the APK" test would splice several unrelated libraries
// into one inventory.
//
// Ownership is recovered in three bounded layers:
//   1. a bare `libapp.so` mapping (older packaging, or an extracted image);
//   2. the stored `lib/<abi>/libapp.so` entry of a ZIP container, resolved from
//      the central directory and rebased onto the same page granularity the
//      kernel used, so the executable ranges of one image can be attributed;
//   3. a page-aligned ELF header probe, kept as a fallback for a container that
//      is not a readable ZIP. That layer cannot tell sibling images apart, so it
//      is used only when layers 1 and 2 produced nothing; the resolver's
//      unique-match requirement still fails closed on a mixed inventory.
// ---------------------------------------------------------------------------

/** Discovery layers, recorded per file so each probe runs at most once. */
struct ContainerProbe {
    ContainerProbe(std::string path_value, uint64_t inode_value)
        : path(std::move(path_value)), inode(inode_value) {}

    std::string path;
    uint64_t inode = 0;
    bool zip_done = false;
    uint64_t zip_retry_at_ns = 0;
    bool embedded_done = false;
    std::optional<dock_motion::LibappContainer> zip;
    std::optional<dock_motion::LibappContainer> embedded;
};

constexpr size_t kContainerProbesPerScan = 8;
constexpr size_t kContainerProbeLimit = 2048;
constexpr uint64_t kContainerMinBytes = 64U * 1024U;
constexpr size_t kElfProbeStride = 4096;
constexpr unsigned kElfProbeSlots = 4;
constexpr size_t kElfProbeBytes = 64 + 128 * 56;

std::vector<ContainerProbe> container_probes;

/** Deduplication slot for a container probe, keyed by path and inode. */
size_t probe_slot(const std::string &path, uint64_t inode) {
    for (size_t index = 0; index < container_probes.size(); ++index) {
        const auto &probe = container_probes[index];
        if (probe.path == path && probe.inode == inode) return index;
    }
    if (container_probes.size() >= kContainerProbeLimit) return container_probes.size();
    container_probes.push_back(ContainerProbe{path, inode});
    return container_probes.size() - 1;
}

/**
 * Fallback discovery for a container that is not a readable ZIP: find a page
 * aligned ELF header in a readable, non-writable mapping and bound the image from
 * its own segment table.
 */
std::optional<dock_motion::LibappContainer> probe_embedded_image(
    const dock_motion::FileMapping &mapping) {
    const uint64_t length = mapping.end - mapping.begin;
    for (unsigned slot = 0; slot < kElfProbeSlots; ++slot) {
        const uint64_t displacement = slot * kElfProbeStride;
        if (displacement >= length) break;
        const size_t wanted = static_cast<size_t>(
            std::min<uint64_t>(kElfProbeBytes, length - displacement));
        if (wanted < 64) break;
        std::vector<std::byte> header(wanted);
        if (!safe_read(mapping.begin + displacement, std::span(header))) continue;
        const auto image = dock_motion::parse_embedded_image(
            std::span(header), mapping.file_offset + displacement);
        if (!image) continue;
        return dock_motion::LibappContainer{
            mapping.path, image->view_begin, image->view_end};
    }
    return std::nullopt;
}

bool container_is_new(const std::vector<dock_motion::LibappContainer> &result,
    const dock_motion::LibappContainer &candidate) {
    return std::ranges::none_of(result, [&](const auto &known) {
        return known.path == candidate.path && known.view_begin == candidate.view_begin
            && known.view_end == candidate.view_end;
    });
}

void append_container(std::vector<dock_motion::LibappContainer> &result,
    const std::optional<dock_motion::LibappContainer> &candidate) {
    if (candidate && container_is_new(result, *candidate)) result.push_back(*candidate);
}

/** Candidates ordered by mapped bytes so a bounded budget still reaches the AOT image. */
std::vector<std::pair<std::string, uint64_t>> probe_candidates(
    const std::vector<dock_motion::FileMapping> &entries, bool embedded_layer) {
    struct Candidate {
        uint64_t inode = 0;
        uint64_t bytes = 0;
        std::string path;
    };
    std::vector<Candidate> candidates;
    for (const auto &entry : entries) {
        if (entry.inode == 0 || entry.writable) continue;
        const std::string_view path = dock_motion::strip_deleted(entry.path);
        if (path.empty() || path.front() != '/') continue;
        // Ordinary ELF libraries are not Dart snapshots. Previously probing
        // libhwui/pdfium/GLES etc. filled the candidate cache before libapp
        // appeared, then copied tens of MB that could never contain our code.
        if (!path.ends_with(".apk") && !dock_motion::libapp_path(path)) continue;
        const std::string owned(path);
        const auto found = std::ranges::find_if(candidates, [&](const Candidate &candidate) {
            return candidate.inode == entry.inode || candidate.path == owned;
        });
        const uint64_t bytes = entry.end - entry.begin;
        if (found == candidates.end()) candidates.push_back({entry.inode, bytes, owned});
        else found->bytes += bytes;
    }
    std::ranges::sort(candidates, [](const Candidate &left, const Candidate &right) {
        return left.bytes > right.bytes;
    });
    std::vector<std::pair<std::string, uint64_t>> result;
    size_t budget = kContainerProbesPerScan;
    for (const auto &candidate : candidates) {
        if (candidate.bytes < kContainerMinBytes || budget == 0) break;
        const size_t slot = probe_slot(candidate.path, candidate.inode);
        if (slot >= container_probes.size()) break;
        const bool done = embedded_layer
            ? container_probes[slot].embedded_done : container_probes[slot].zip_done;
        if (done) continue;
        if (!embedded_layer && container_probes[slot].zip_retry_at_ns > monotonic_now_ns()) continue;
        --budget;
        result.emplace_back(candidate.path, candidate.inode);
    }
    return result;
}

/** One-shot report per distinct signature, bounded so a log cannot grow forever. */
bool claim_report(const std::string &signature) {
    constexpr size_t kMaxReports = 96;
    static std::mutex mutex;
    static std::vector<std::string> reported;
    std::lock_guard lock(mutex);
    if (std::ranges::find(reported, signature) != reported.end()) return false;
    if (reported.size() >= kMaxReports) return false;
    reported.push_back(signature);
    return true;
}

/** Log the inventory once per distinct container set so a failure is diagnosable. */
void report_containers(const std::vector<dock_motion::LibappContainer> &containers,
    const char *source, size_t entries) {
    std::string signature = source;
    for (const auto &container : containers) {
        signature += '|' + container.path + ':' + std::to_string(container.view_begin)
            + ':' + std::to_string(container.view_end);
    }
    if (!claim_report(signature)) return;
    for (const auto &container : containers) {
        __android_log_print(ANDROID_LOG_INFO, kTag,
            "motion container source=%s entries=%zu path=%s view=0x%llx bytes=0x%llx",
            source, entries, container.path.c_str(),
            static_cast<unsigned long long>(container.view_begin),
            static_cast<unsigned long long>(container.view_end - container.view_begin));
    }
    if (containers.empty()) {
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "motion container absent: no AOT image located across %zu file mappings",
            entries);
        return;
    }
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "motion container ready source=%s count=%zu", source, containers.size());
}

/**
 * Log the container view once per distinct outcome, next to the file mappings that
 * actually back it and the executable ranges selected from them. A container that
 * is discovered but selects nothing looks identical to no container at all
 * from the outside, and that pair of facts is what tells the two apart.
 */
void report_image(const std::vector<dock_motion::LibappContainer> &containers,
    const std::vector<dock_motion::FileMapping> &entries,
    const std::vector<dock_motion::ExecutableMapping> &mappings) {
    std::string signature = "image";
    for (const auto &container : containers) {
        signature += '|' + container.path + ':' + std::to_string(container.view_begin)
            + ':' + std::to_string(container.view_end);
    }
    signature += '#';
    for (const auto &mapping : mappings) {
        signature += std::to_string(mapping.begin) + ':' + std::to_string(mapping.file_offset)
            + ',';
    }
    if (!claim_report(signature)) return;

    constexpr size_t kMaxContainers = 3;
    constexpr size_t kMaxEntriesPerContainer = 8;
    for (size_t index = 0; index < containers.size() && index < kMaxContainers; ++index) {
        const auto &container = containers[index];
        size_t shown = 0;
        for (const auto &entry : entries) {
            if (shown >= kMaxEntriesPerContainer) break;
            if (dock_motion::strip_deleted(entry.path) != container.path) continue;
            ++shown;
            __android_log_print(ANDROID_LOG_INFO, kTag,
                "motion image map path=%s off=0x%llx bytes=0x%llx exec=%d write=%d in_view=%d",
                container.path.c_str(),
                static_cast<unsigned long long>(entry.file_offset),
                static_cast<unsigned long long>(entry.end - entry.begin),
                entry.executable ? 1 : 0, entry.writable ? 1 : 0,
                (entry.file_offset >= container.view_begin
                    && entry.file_offset < container.view_end) ? 1 : 0);
        }
    }
    for (const auto &mapping : mappings) {
        __android_log_print(ANDROID_LOG_INFO, kTag,
            "motion image owner begin=0x%llx end=0x%llx offset=0x%llx inode=%llu",
            static_cast<unsigned long long>(mapping.begin),
            static_cast<unsigned long long>(mapping.end),
            static_cast<unsigned long long>(mapping.file_offset),
            static_cast<unsigned long long>(mapping.inode));
    }
}

/** Resolve the AOT image's container, recording each layer so it runs at most once. */
bool collect_containers(const std::vector<dock_motion::FileMapping> &entries,
    std::vector<dock_motion::LibappContainer> &containers, const char *&source) {
    // Layer 1: the AOT image is its own file.
    for (const auto &entry : entries) {
        const std::string_view path = dock_motion::strip_deleted(entry.path);
        if (!dock_motion::libapp_path(path)) continue;
        append_container(containers,
            dock_motion::LibappContainer{std::string(path), 0, UINT64_MAX});
    }
    if (!containers.empty()) {
        source = "bare";
        return true;
    }

    // Layer 2: the AOT image is a stored entry of an application container.
    for (const auto &probe : container_probes) {
        if (probe.zip_done) append_container(containers, probe.zip);
    }
    if (containers.empty()) {
        for (const auto &candidate : probe_candidates(entries, false)) {
            const size_t slot = probe_slot(candidate.first, candidate.second);
            if (slot >= container_probes.size()) break;
            auto &probe = container_probes[slot];
            const uint64_t now = monotonic_now_ns();
            probe.zip_retry_at_ns = now > UINT64_MAX - 60000000000ULL
                ? UINT64_MAX : now + 60000000000ULL;
            const auto entry = dock_motion::zip_stored_libapp(candidate.first);
            if (!entry) continue;
            probe.zip_done = true;
            probe.zip = dock_motion::LibappContainer{candidate.first,
                page_down(entry->first), page_up(entry->first + entry->second)};
        }
        for (const auto &probe : container_probes) {
            if (probe.zip_done) append_container(containers, probe.zip);
        }
    }
    if (!containers.empty()) {
        source = "zip";
        return true;
    }

    // Layer 3: container readable but not a ZIP; probe embedded ELF headers.
    for (const auto &probe : container_probes) {
        if (probe.embedded_done) append_container(containers, probe.embedded);
    }
    if (containers.empty()) {
        for (const auto &candidate : probe_candidates(entries, true)) {
            const size_t slot = probe_slot(candidate.first, candidate.second);
            if (slot >= container_probes.size()) break;
            auto &probe = container_probes[slot];
            probe.embedded_done = true;
            for (const auto &entry : entries) {
                if (entry.inode != candidate.second || entry.writable) continue;
                if (dock_motion::strip_deleted(entry.path) != candidate.first) continue;
                auto found = probe_embedded_image(entry);
                if (!found) continue;
                found->path = candidate.first;
                probe.embedded = found;
                break;
            }
        }
        for (const auto &probe : container_probes) {
            if (probe.embedded_done) append_container(containers, probe.embedded);
        }
    }
    source = containers.empty() ? "none" : "embedded";
    return !containers.empty();
}

std::optional<std::vector<dock_motion::ExecutableMapping>> current_mappings() {
    std::ifstream maps("/proc/self/maps");
    if (!maps) return {};
    const auto entries = dock_motion::parse_file_mappings(maps);

    std::vector<dock_motion::LibappContainer> containers;
    const char *source = "none";
    collect_containers(entries, containers, source);
    report_containers(containers, source, entries.size());
    auto mappings = dock_motion::executable_libapp_mappings(entries, containers);
    report_image(containers, entries, mappings);
    return mappings;
}

/** A silent resolver looks like a working one; report the first failing stage. */
void report_resolution(const std::vector<dock_motion::ExecutableMapping> &mappings,
    const char *stage) {
    std::string signature = std::string("stage=") + stage;
    uint64_t bytes = 0;
    for (const auto &mapping : mappings) {
        signature += '|' + std::to_string(mapping.begin) + ':' + std::to_string(mapping.file_offset);
        bytes += mapping.end - mapping.begin;
    }
    if (!claim_report(signature)) return;
    __android_log_print(ANDROID_LOG_WARN, kTag,
        "motion resolve stalled stage=%s ranges=%zu bytes=0x%llx", stage, mappings.size(),
        static_cast<unsigned long long>(bytes));
}
bool stable_read(const TargetAddresses &locations, const TargetSources &expected,
    std::array<PatchWords, kTargetCount> &words) {
    const auto before = current_mappings();
    if (!before || dock_motion::mapping_state(*before, locations, expected, kPatchBytes)
            != dock_motion::MappingState::same) return false;
    for (size_t i = 0; i < locations.size(); ++i) {
        if (!safe_read(locations[i], std::as_writable_bytes(std::span(&words[i], 1)))) return false;
    }
    const auto after = current_mappings();
    return after && dock_motion::mapping_state(*after, locations, expected, kPatchBytes)
            == dock_motion::MappingState::same;
}

// Steady-state reader: read the live words at the recorded slot addresses and nothing else.
//
// The validated variant above rebuilds the whole /proc/self/maps inventory (twice per call) so it
// can prove that the same image generation is still mapped at those offsets. That proof is what
// the health pass was paying for: at the health cadence every pass rebuilt the inventory once at
// the top and twice per bank, which measured 22% of a core inside the launcher. A slot whose live
// words still equal the recorded patch is a working patch; if the image was replaced the words no
// longer match, which fails this check and drops straight into the validated repair path.
template <size_t kTargets>
bool read_patch_words(const std::array<uintptr_t, kTargets> &locations,
    const std::array<dock_motion::CodeSource, kTargets> &,
    std::array<PatchWords, kTargets> &observed) {
    for (size_t i = 0; i < locations.size(); ++i) {
        if (!safe_read(locations[i], std::as_writable_bytes(std::span(&observed[i], 1)))) {
            return false;
        }
    }
    return true;
}

bool stable_read(uintptr_t address, const dock_motion::CodeSource &source,
    PatchWords &words) {
    const std::array<uintptr_t, 1> location{address};
    const std::array<dock_motion::CodeSource, 1> expected{source};
    const auto before = current_mappings();
    if (!before || dock_motion::mapping_state(*before, location, expected, kPatchBytes)
            != dock_motion::MappingState::same) return false;
    if (!safe_read(address, std::as_writable_bytes(std::span(&words, 1)))) return false;
    const auto after = current_mappings();
    return after && dock_motion::mapping_state(*after, location, expected, kPatchBytes)
            == dock_motion::MappingState::same;
}

struct OwnedRanges {
    std::vector<std::vector<uint32_t>> storage;
    std::vector<dock_motion::CodeRange> ranges;
};

std::optional<OwnedRanges> copy_generation_code(
    const std::vector<dock_motion::ExecutableMapping> &mappings) {
    if (mappings.empty()) return {};
    OwnedRanges owned;
    owned.storage.reserve(mappings.size());
    owned.ranges.reserve(mappings.size());
    for (const auto &mapping : mappings) {
        const size_t length = mapping.end - mapping.begin;
        owned.storage.emplace_back(length / sizeof(uint32_t));
        auto &copy = owned.storage.back();
        // Bounded scan reads avoid a second full-image staging allocation and
        // preserve all-or-nothing publication of the generation's OwnedRanges.
        auto bytes = std::as_writable_bytes(std::span(copy));
        for (size_t offset = 0; offset < bytes.size(); offset += 65536) {
            const size_t count = std::min<size_t>(65536, bytes.size() - offset);
            errno = 0;
            if (!safe_read(mapping.begin + offset, bytes.subspan(offset, count))) {
                const int observed_errno = errno;
                const std::string signature = "copy-read|" + std::to_string(mapping.inode) + "|"
                    + std::to_string(mapping.file_offset) + "|" + std::to_string(observed_errno);
                if (claim_report(signature)) __android_log_print(ANDROID_LOG_WARN, kTag,
                    "motion copy read failed inode=%llu file_off=%#llx address=%#llx "
                    "completed=%zu requested=%zu observed_errno=%d; retry remains armed",
                    static_cast<unsigned long long>(mapping.inode), static_cast<unsigned long long>(mapping.file_offset),
                    static_cast<unsigned long long>(mapping.begin + offset), offset, count, observed_errno);
                return {};
            }
        }
        owned.ranges.push_back({mapping.begin, std::span<const uint32_t>(copy)});
    }
    const auto after = current_mappings();
    if (!after || !mapping_subset(mappings, *after)) {
        report_resolution(mappings, "copy-inventory-changed");
        return {};
    }
    return owned;
}

bool distinct_targets(const TargetAddresses &locations) {
    for (size_t left = 0; left < locations.size(); ++left) {
        if (locations[left] == 0 || locations[left] % alignof(uint32_t) != 0) return false;
        for (size_t right = left + 1; right < locations.size(); ++right) {
            if (locations[left] == locations[right]) return false;
        }
    }
    return true;
}

std::optional<ResolvedInstance> resolve_generation(
    const std::vector<dock_motion::ExecutableMapping> &mappings) {
    try {
        auto owned = copy_generation_code(mappings);
        if (!owned) {
            report_resolution(mappings, "copy");
            return {};
        }
        // The generation's load bias turns the resolver's contract-shaped RVAs
        // back into runtime addresses (they must round-trip onto the same
        // mapping, which the source check below proves).
        uint64_t load_bias = 0;
        if (const auto key = dock_motion::generation_key(mappings.front())) {
            load_bias = key->load_bias;
        }
        const auto targets = dock_motion::resolve_hook_targets(owned->ranges, load_bias);
        if (!targets) {
            report_resolution(mappings, "resolve");
            return {};
        }
        const auto &resolution = targets->resolution;
        const auto locations = addresses(resolution);
        if (!distinct_targets(locations)) {
            report_resolution(mappings, "distinct");
            return {};
        }
        TargetSources target_sources{};
        if (!dock_motion::sources_for(mappings, locations, kPatchBytes, target_sources)) {
            report_resolution(mappings, "sources");
            return {};
        }
        std::array<PatchWords, kTargetCount> originals{};
        if (!stable_read(locations, target_sources, originals)) {
            report_resolution(mappings, "stable");
            return {};
        }
        for (size_t i = 0; i < locations.size(); ++i) {
            const auto copied = dock_motion::at(owned->ranges, locations[i], originals[i].size());
            if (copied.size() != originals[i].size()
                || !std::equal(copied.begin(), copied.end(), originals[i].begin())) {
                report_resolution(mappings, "words");
                return {};
            }
            // The contract's original words must describe the same prologue the
            // validated live read produced; anything else is a resolver bug.
            const auto &declared = targets->targets[i].original_words;
            if (declared.size() != originals[i].size()
                || !std::equal(declared.begin(), declared.end(), originals[i].begin())) {
                report_resolution(mappings, "contract");
                return {};
            }
        }
        std::optional<dock_motion::CodeSource> unlock_source;
        std::optional<PatchWords> unlock_original;
        if (resolution.unlock) {
            if (!targets->unlock_target
                || std::ranges::find(locations, resolution.unlock->scale) != locations.end()
                || resolution.unlock->scale == 0
                || resolution.unlock->scale % alignof(uint32_t) != 0) {
                report_resolution(mappings, "unlock-distinct");
                return {};
            }
            const std::array<uintptr_t, 1> unlock_location{resolution.unlock->scale};
            std::array<dock_motion::CodeSource, 1> unlock_sources{};
            if (!dock_motion::sources_for(
                    mappings, unlock_location, kPatchBytes, unlock_sources)) {
                report_resolution(mappings, "unlock-source");
                return {};
            }
            std::array<PatchWords, 1> unlock_words{};
            const auto before = current_mappings();
            if (!before || dock_motion::mapping_state(*before, unlock_location,
                    unlock_sources, kPatchBytes) != dock_motion::MappingState::same
                || !safe_read(unlock_location[0],
                    std::as_writable_bytes(std::span(&unlock_words[0], 1)))) {
                report_resolution(mappings, "unlock-stable");
                return {};
            }
            const auto after = current_mappings();
            if (!after || dock_motion::mapping_state(*after, unlock_location,
                    unlock_sources, kPatchBytes) != dock_motion::MappingState::same) {
                report_resolution(mappings, "unlock-stable");
                return {};
            }
            const auto copied = dock_motion::at(
                owned->ranges, unlock_location[0], unlock_words[0].size());
            if (copied.size() != unlock_words[0].size()
                || !std::equal(copied.begin(), copied.end(), unlock_words[0].begin())
                || targets->unlock_target->original_words.size() != unlock_words[0].size()
                || !std::equal(targets->unlock_target->original_words.begin(),
                    targets->unlock_target->original_words.end(), unlock_words[0].begin())) {
                report_resolution(mappings, "unlock-words");
                return {};
            }
            unlock_source = unlock_sources[0];
            unlock_original = unlock_words[0];
        }
        return ResolvedInstance{resolution, mappings, target_sources, originals,
            targets->targets, unlock_source, unlock_original, targets->unlock_target,
            targets->evidence};
    } catch (...) {
        report_resolution(mappings, "exception");
        return {};
    }
}

void publish_layout(size_t index, const dock_motion::Layout &layout) {
    const auto &symbols = kBankSymbols[index];
    *symbols.params_class_id = layout.params_class_id;
    *symbols.double_class_id = layout.double_class_id;
    *symbols.tagged_header_offset = layout.tagged_header_offset;
    *symbols.class_id_shift = layout.class_id_shift;
    *symbols.class_id_mask = layout.class_id_mask;
    *symbols.alpha_offset = layout.alpha_offset;
    *symbols.scale_offset = layout.scale_offset;
    *symbols.surface_offset = layout.surface_offset;
    *symbols.recents_offset = layout.recents_offset;
    *symbols.double_value_offset = layout.double_value_offset;
    *symbols.false_from_null = layout.false_from_null;
}

void publish_unlock_layout(size_t index, const dock_motion::UnlockResolution &unlock) {
    const auto &symbols = kBankSymbols[index];
    const auto &layout = unlock.layout;
    *symbols.unlock_state_widget_offset = layout.state_widget_offset;
    *symbols.unlock_widget_cell_offset = layout.widget_cell_offset;
    *symbols.unlock_cell_container_offset = layout.cell_container_offset;
    *symbols.unlock_call_return = unlock.call_return;
    for (size_t item = 0; item < layout.hotseat_containers.size(); ++item) {
        *symbols.unlock_hotseat_containers[item] = layout.hotseat_containers[item];
    }
}

bool same_instance(const HookBank &bank, const ResolvedInstance &instance) {
    if (!dock_motion::same_resolution(bank.resolution, instance.resolution)) return false;
    for (size_t i = 0; i < bank.slots.size(); ++i) {
        if (!(bank.slots[i].source == instance.sources[i])) return false;
    }
    if (bank.unlock_available) {
        if (!instance.unlock_source
            || !(bank.unlock_slots[0].source == *instance.unlock_source)) return false;
    }
    return true;
}

HookBank make_bank(size_t index, const ResolvedInstance &instance) {
    const auto &symbols = kBankSymbols[index];
    HookBank bank{index, instance.resolution, instance.mappings, {{
        {instance.resolution.scale, symbols.replacements[0], symbols.originals[0],
            instance.sources[0], instance.original_words[0]},
        {instance.resolution.animate, symbols.replacements[1], symbols.originals[1],
            instance.sources[1], instance.original_words[1]},
        {instance.resolution.set, symbols.replacements[2], symbols.originals[2],
            instance.sources[2], instance.original_words[2]},
    }}, {}, false};
    if (instance.resolution.unlock && instance.unlock_source && instance.unlock_original_words) {
        bank.unlock_slots[0] = {instance.resolution.unlock->scale,
            symbols.unlock_replacement, symbols.unlock_original, *instance.unlock_source,
            *instance.unlock_original_words};
        bank.unlock_available = true;
    }
    const char* ids[]={"home.dock.motion.scale","home.dock.motion.animate","home.dock.motion.set"};
    for(size_t i=0;i<bank.slots.size();++i)bank.slots[i].diagnostic_id=ids[i];
    bank.unlock_slots[0].diagnostic_id="home.dock.motion.unlock";
    return bank;
}

// ---------------------------------------------------------------------------
// Slot lifecycle through the shared NativeHookRuntime.
//
// install_slot / restore_patch_words / ensure_slots_live / health moved into
// nativehook/hook_bank.h so Rust and C targets drive the same state machine.
// The dock contributes only the memory accessors, the logging format and the
// guard counter below; the invariants (continuation never null, foreign edits
// untouched, re-arm only while the generation holds) are the runtime's.
// ---------------------------------------------------------------------------

nhk::InlineHookHost<kPatchBytes / sizeof(uint32_t)> &slot_host() {
    static nhk::InlineHookHost<kPatchBytes / sizeof(uint32_t)> host = [] {
        nhk::InlineHookHost<kPatchBytes / sizeof(uint32_t)> value;
        value.read_slot = [](const HookSlot &slot, PatchWords &words) {
            return stable_read(slot.address, slot.source, words);
        };
        value.write_slot = [](HookSlot& slot,const PatchWords& expected,const PatchWords& wanted) {
            nhk::CodePatchOps<kPatchBytes / sizeof(uint32_t)> ops{slot.address,slot.source};
            return nhk::WriteCodePatch(ops,slot.address,slot.source,expected,wanted,slot.write_journal);
        };
        value.settle_write = [](HookSlot& slot) {
            auto& journal=slot.write_journal;
            nhk::CodePatchOps<kPatchBytes / sizeof(uint32_t)> ops{journal.address,journal.source};
            return nhk::RecoverCodePatch(ops,journal);
        };
        value.hook_install = [](void *target, void *replacement, void **original) {
            const auto &api = nhk::LsposedInlineBackend::instance().entries();
            if (api.hook_func != nullptr) return api.hook_func(target, replacement, original);
            return hook_function != nullptr ? hook_function(target, replacement, original) : -1;
        };
        value.hook_uninstall = [](void *target) {
            const auto &api = nhk::LsposedInlineBackend::instance().entries();
            if (api.unhook_func != nullptr) return api.unhook_func(target);
            return unhook_function != nullptr ? unhook_function(target) : -1;
        };
        value.protect_range = [](uintptr_t address, size_t bytes) {
            return protect_patch_range(address, bytes);
        };
        value.on_diagnostic=[](const nhk::DiagnosticEvent& event){
            size_t index=event.file_offset; // image-relative evidence; does not dereference a target
            nhk::android_diagnostics::bank("home.dock.motion",index,event,"Dock 动画跟随");
        };
        value.on_guard = [](const nhk::HookEvent &event) {
            dock_motion_guard_events.fetch_add(1, std::memory_order_relaxed);
            __android_log_print(ANDROID_LOG_ERROR, kTag, "%s", event.reason);
        };
        value.on_info = [](const nhk::HookEvent &event) {
            __android_log_print(ANDROID_LOG_INFO, kTag, "%s", event.reason);
        };
        return value;
    }();
    return host;
}

constexpr std::array<size_t, kTargetCount> kInstallOrder{1, 2, 0};
constexpr std::array<size_t, 1> kUnlockInstallOrder{0};

constexpr uint64_t kPipelineReportNs = 10000000000ULL;

bool monotonic_ns(uint64_t &value) {
    timespec now{};
    if (clock_gettime(CLOCK_MONOTONIC, &now) != 0) return false;
    value = static_cast<uint64_t>(now.tv_sec) * 1000000000ULL + now.tv_nsec;
    return true;
}

/**
 * Low-rate ground truth for the whole native chain: whether the Dart hooks still execute
 * (entry), whether they publish a packed sample (publish), whether a replacement is on the
 * stack right now (callbacks) and whether the health pass believes the bank is live. Both
 * a silent hook loss and a healthy idle desktop produce no other log line, so without this
 * the two are indistinguishable. Must be called with hook_mutex held.
 */
void report_pipeline(bool healthy) {
    static uint64_t next_ns = 0;
    static uint64_t entry = 0;
    static uint64_t publish = 0;
    static uint64_t callbacks = 0;
    static uint64_t guard = 0;
    static uint64_t auto_aim_entry = 0;
    static uint64_t auto_aim_publish = 0;
    static uint64_t aim_receiver_bad = 0;
    static uint64_t aim_widget_bad = 0;
    static uint64_t aim_cell_bad = 0;
    static uint64_t aim_container_miss = 0;
    uint64_t now = 0;
    if (!monotonic_ns(now)) return;
    if (next_ns == 0) next_ns = now + kPipelineReportNs;
    if (now < next_ns) return;
    next_ns = now + kPipelineReportNs;
    const uint64_t current_entry = dock_motion_entry_hits.load(std::memory_order_relaxed);
    const uint64_t current_publish = dock_motion_publish_hits.load(std::memory_order_relaxed);
    const uint64_t current_callbacks = dock_motion_active_callbacks.load(std::memory_order_relaxed);
    const uint64_t current_guard = dock_motion_guard_events.load(std::memory_order_relaxed);
    const uint64_t current_auto_aim_entry =
        dock_auto_aim_entry_hits.load(std::memory_order_relaxed);
    const uint64_t current_auto_aim_publish =
        dock_auto_aim_publish_hits.load(std::memory_order_relaxed);
    const uint64_t current_aim_receiver_bad =
        dock_auto_aim_receiver_bad.load(std::memory_order_relaxed);
    const uint64_t current_aim_widget_bad =
        dock_auto_aim_widget_bad.load(std::memory_order_relaxed);
    const uint64_t current_aim_cell_bad =
        dock_auto_aim_cell_bad.load(std::memory_order_relaxed);
    const uint64_t current_aim_container_miss =
        dock_auto_aim_container_miss.load(std::memory_order_relaxed);
    const uint32_t current_subscribed = dock_motion_subscribed.load(std::memory_order_relaxed);
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "motion pipeline subscribed=%u healthy=%d banks=%zu entry=%llu(+%llu) publish=%llu(+%llu) aimEntry=%llu(+%llu) aimPublish=%llu(+%llu) aimReject rx=%llu(+%llu) widget=%llu(+%llu) cell=%llu(+%llu) container=%llu(+%llu) callbacks=%llu(+%llu) guard=%llu(+%llu)",
        current_subscribed, healthy ? 1 : 0, hook_banks.size(),
        static_cast<unsigned long long>(current_entry),
        static_cast<unsigned long long>(current_entry - entry),
        static_cast<unsigned long long>(current_publish),
        static_cast<unsigned long long>(current_publish - publish),
        static_cast<unsigned long long>(current_auto_aim_entry),
        static_cast<unsigned long long>(current_auto_aim_entry - auto_aim_entry),
        static_cast<unsigned long long>(current_auto_aim_publish),
        static_cast<unsigned long long>(current_auto_aim_publish - auto_aim_publish),
        static_cast<unsigned long long>(current_aim_receiver_bad),
        static_cast<unsigned long long>(current_aim_receiver_bad - aim_receiver_bad),
        static_cast<unsigned long long>(current_aim_widget_bad),
        static_cast<unsigned long long>(current_aim_widget_bad - aim_widget_bad),
        static_cast<unsigned long long>(current_aim_cell_bad),
        static_cast<unsigned long long>(current_aim_cell_bad - aim_cell_bad),
        static_cast<unsigned long long>(current_aim_container_miss),
        static_cast<unsigned long long>(current_aim_container_miss - aim_container_miss),
        static_cast<unsigned long long>(current_callbacks),
        static_cast<unsigned long long>(current_callbacks - callbacks),
        static_cast<unsigned long long>(current_guard),
        static_cast<unsigned long long>(current_guard - guard));
    entry = current_entry;
    publish = current_publish;
    auto_aim_entry = current_auto_aim_entry;
    auto_aim_publish = current_auto_aim_publish;
    aim_receiver_bad = current_aim_receiver_bad;
    aim_widget_bad = current_aim_widget_bad;
    aim_cell_bad = current_aim_cell_bad;
    aim_container_miss = current_aim_container_miss;
    callbacks = current_callbacks;
    guard = current_guard;
}

bool bank_healthy(HookBank &bank) {
    // Steady state reads the slot words only: no /proc/self/maps inventory is built here. The
    // generation proof runs in the periodic scan and in the validated repair path below it.
    return nhk::slots_healthy<kTargetCount, kPatchBytes / sizeof(uint32_t)>(
        bank.slots,
        [](const std::array<uintptr_t, kTargetCount> &locations,
            const TargetSources &expected,
            std::array<PatchWords, kTargetCount> &observed) {
            return read_patch_words(locations, expected, observed);
        });
}

bool unlock_healthy(HookBank &bank) {
    if (!bank.unlock_available) return true;
    return nhk::slots_healthy<1, kPatchBytes / sizeof(uint32_t)>(
        bank.unlock_slots,
        [](const std::array<uintptr_t, 1> &locations,
            const std::array<dock_motion::CodeSource, 1> &expected,
            std::array<PatchWords, 1> &observed) {
            return read_patch_words(locations, expected, observed);
        });
}

bool add_instance(const ResolvedInstance &instance) {
    if (std::ranges::any_of(hook_banks,
            [&](const auto &bank) { return same_instance(bank, instance); })) return false;
    size_t index = hook_banks.size();
    if (index >= kBankSymbols.size()) {
        // Fail closed. Every bank stays bound to the generation that installed it for
        // the whole process lifetime (the contract in dock_native_layout.h), so a
        // callback that entered an older generation can always finish safely.
        //
        // Recycling was considered and deliberately rejected. Judging bank liveness by
        // exact mapping-inventory identity is a bet: the kernel splits and merges VMAs
        // (an mprotect inside a segment splits the /proc/self/maps entry - including
        // splits caused by this module's own inline-patch protection flips), and a
        // split or merge makes a *live* generation fail the exact-match test. Recycling
        // that bank republishes its layout symbols under a new generation while the old
        // replacement is still executing and still reading them: a memory-safety
        // hazard, not a performance trade-off. The scenario needs 16 generations in one
        // process before it can arise, so refusing is the cheap side of the trade.
        if (!capacity_reported) {
            capacity_reported = true;
            __android_log_print(ANDROID_LOG_WARN, kTag,
                "motion runtime bank capacity reached; refusing new generations (fail closed)");
        }
        return false;
    }
    // Publish the layout before installing: the replacement reads these symbols.
    publish_layout(index, instance.resolution.layout);
    if (instance.resolution.unlock) {
        publish_unlock_layout(index, *instance.resolution.unlock);
    }
    HookBank replacement = make_bank(index, instance);
    hook_banks.push_back(std::move(replacement));
    auto &bank = hook_banks[index];
    const bool installed = ensure_slots_live(bank.slots, slot_host(), kInstallOrder)
        && bank_healthy(bank);
    const bool unlock_installed = !bank.unlock_available
        || (ensure_slots_live(bank.unlock_slots, slot_host(), kUnlockInstallOrder)
            && unlock_healthy(bank));
    __android_log_print(installed ? ANDROID_LOG_INFO : ANDROID_LOG_WARN, kTag,
        "motion runtime bank=%zu paramsCID=%u doubleCID=%u install=%s unlock=%s",
        index, instance.resolution.layout.params_class_id,
        instance.resolution.layout.double_class_id, installed ? "complete" : "partial",
        !bank.unlock_available ? "unresolved"
            : unlock_installed ? "live-projection" : "partial");
    return installed;
}

bool maintain_dock_motion_hooks_impl(bool force) {
    std::lock_guard lock(hook_mutex);
    // The inventory is a full /proc/self/maps parse, and it only exists to prove that the image
    // generation is unchanged. It is therefore rebuilt when a scan is already due (or every
    // kInventoryScanIntervalNs as a backstop), while the steady state verifies each slot by its
    // recorded words. Before this split the per-pass inventory rebuild cost 22% of a core in the
    // launcher, permanently and regardless of whether the Dock feature was even enabled.
    const uint64_t now_ns = monotonic_now_ns();
    const bool periodic_scan = last_inventory_scan_ns == 0 ||
        (now_ns != 0 && now_ns - last_inventory_scan_ns >= kInventoryScanIntervalNs);
    std::optional<std::vector<dock_motion::ExecutableMapping>> inventory;
    bool inventory_changed = false;
    // Builds the inventory at most once per pass, and only when the pass actually needs it. Every
    // reader below must go through this: dereferencing an empty optional here is what crashed the
    // health worker (a heap fault in the launcher, SIGSEGV in hc-dock-health).
    const auto acquire_inventory = [&]() -> bool {
        if (inventory) return true;
        inventory = current_mappings();
        if (!inventory) {
            report_pipeline(false);
            deactivate_dock_motion();
            return false;
        }
        inventory_changed = *inventory != last_inventory;
        if (inventory_changed) {
            last_inventory = *inventory;
            settling_scans = kInventorySettlingScans;
            scan_cooldown = 0;
        }
        if (now_ns != 0) last_inventory_scan_ns = now_ns;
        return true;
    };
    if (force || periodic_scan) {
        if (!acquire_inventory()) return false;
    }

    // Page-lifetime policy first: the guard must already be installed before a
    // patch range is registered, otherwise a discard can land in the window
    // between registration and guard installation.
    maybe_install_madvise_guard();

    bool healthy = false;
    for (auto &bank : hook_banks) {
        if (inventory) {
            const auto state = dock_motion::mapping_state(*inventory, addresses(bank),
                sources(bank), kPatchBytes);
            if (state != dock_motion::MappingState::same) continue;
        }
        // Steady state cost: one word read per slot, no inventory. The validated repair probe
        // runs only after this verification fails, so a lost patch is still healed immediately.
        bool recents_healthy = bank_healthy(bank);
        if (!recents_healthy
            && ensure_slots_live(bank.slots, slot_host(), kInstallOrder)) {
            recents_healthy = bank_healthy(bank);
        }
        if (recents_healthy) healthy = true;
        // AUTO_AIM is optional and never takes the established recents channel down. Repair its
        // exact-scale setter independently whenever this generation still owns the code mapping.
        if (bank.unlock_available && !unlock_healthy(bank)) {
            (void)ensure_slots_live(
                bank.unlock_slots, slot_host(), kUnlockInstallOrder);
        }
    }

    bool scan = force || inventory_changed || !healthy;
    if (!scan && settling_scans != 0) {
        if (scan_cooldown == 0) scan = true;
        else --scan_cooldown;
    }
    if (scan) {
        // A cheap pass can turn out unhealthy, which makes this branch run without the entry block
        // having built anything: acquire first, use second.
        if (!acquire_inventory()) return false;
        const auto generations = dock_motion::runtime_generations(*inventory);
        for (const auto &generation : generations) {
            const auto instance = resolve_generation(generation);
            if (instance && add_instance(*instance)) healthy = true;
        }
        if (generations.empty()) {
            // A silent resolver is indistinguishable from a working one on the
            // device, so report each distinct executable inventory once.
            static std::string reported_inventory;
            std::string signature;
            for (const auto &mapping : *inventory) {
                signature += std::to_string(mapping.inode) + ':'
                    + std::to_string(mapping.begin) + ':'
                    + std::to_string(mapping.file_offset) + ';';
            }
            if (signature != reported_inventory) {
                reported_inventory = signature;
                __android_log_print(ANDROID_LOG_WARN, kTag,
                    "motion resolver idle: executable=%zu generations=0, no hook bank",
                    inventory->size());
            }
        }
        if (settling_scans != 0) --settling_scans;
        scan_cooldown = healthy ? kScanCooldownChecks : kScanCooldownChecks * 2;
    }

    // A scan can install a bank after the first health pass.
    if (!healthy) {
        for (auto &bank : hook_banks) {
            if (bank_healthy(bank)) {
                healthy = true;
                break;
            }
        }
    }
    report_pipeline(healthy);
    if (healthy) activate_dock_motion();
    else deactivate_dock_motion();
    return healthy;
}

// ---------------------------------------------------------------------------
// Optional page-lifetime policy (nativehook/page_guard.h + got_hook_backend.h).
//
// The HyperOS Flutter runtime discards its own code pages with MADV_DONTNEED,
// and a discard that lands on one of our trampoline pages or GOT slots takes
// the hook with it. Hooking that one library's `madvise` import and splitting
// discard requests around registered pages closes the race. This decision
// belongs to the desktop feature - the runtime itself stays policy-free - and
// a failed install only costs the extra protection, never the channel.
// ---------------------------------------------------------------------------

// Guard state machine:
//   0 = pending      - not installed yet, retry on later passes
//   1 = installed    - replacement is live and its forward target is published
//   2 = unavailable  - gave up (budget/parse/import), no slot was left behind
//   3 = installing   - one pass is working on it
//   4 = residual     - a slot may still hold the replacement; the forward target
//                      is kept published and no further install is attempted
std::atomic<uint32_t> madvise_guard_state{0};
std::atomic<uint32_t> madvise_guard_attempts{0};
// The health and layout workers may both ask for protection. This mutex spans
// that check and the protected-page table publication; without it, guard
// maintenance could revoke state 1 after the check but before registration.
std::timed_mutex madvise_guard_mutex;
// Published before the GOT slot can reach the replacement; the hook reads it
// with acquire semantics. Never cleared while a replacement may still be
// reachable - clearing it would turn the runtime's own madvise into a failure.
std::atomic<void *> g_real_madvise{nullptr};
// Install record, so the guard can be re-verified against the live slots
// instead of being assumed healthy for process life.
std::vector<nhk::GotHook<>> g_madvise_hooks;
uint64_t g_madvise_diagnostic_epoch=0;

// Explicit budget: a snapshot larger than this is refused outright rather than
// silently truncated. An image whose tables sit above the first few megabytes
// (a real system runtime has PT_DYNAMIC at vaddr 0x1101638) needs the whole
// range, so a "prefix" constant cannot work.
constexpr uint64_t kGuardImageBudgetBytes = 64ULL * 1024ULL * 1024ULL;
// Large enough for the ELF header plus any legal program header table
// (kMaxProgramHeaders * 56 + 64 = 7232). A fixed 4 KiB window would refuse a
// well-formed image with more than 72 headers.
constexpr size_t kGuardHeaderBytes = 16 * 1024;

std::atomic<uint64_t> g_madvise_retained{0};

int hyperceiler_guarded_madvise(void *address, size_t length, int advice) {
    const auto real = reinterpret_cast<int (*)(void *, size_t, int)>(
        g_real_madvise.load(std::memory_order_acquire));
    if (real == nullptr) {
        // The replacement must never be reachable without its forward target;
        // report an error rather than acting as an unguarded pass-through.
        return -1;
    }
    const uintptr_t begin = reinterpret_cast<uintptr_t>(address);
    const bool protected_request = advice == 4 && begin && length
        && !nhk::add_overflows(begin, length) && begin % nhk::host_page_size() == 0
        && nhk::range_touches_protected_page(begin, length);
    const int result = nhk::guarded_madvise(address, length, advice, real);
    if (result == 0 && protected_request && g_madvise_retained.fetch_add(1) == 0)
        __android_log_print(ANDROID_LOG_INFO, kTag,
            "madvise guard retained registered code during runtime reclaim");
    return result;
}

bool flutter_runtime_path(std::string_view path) {
    constexpr std::string_view kFlutterRuntimeLibrary = "libhyper_os_flutter.so";
    path = dock_motion::strip_deleted(path);
    return path == kFlutterRuntimeLibrary || path.ends_with("/libhyper_os_flutter.so");
}

/**
 * Which file the runtime image is mapped from, plus - when it is a stored entry
 * of a container - the page window that entry occupies inside it.
 *
 * `extractNativeLibs=false` is why the window exists: the kernel maps the
 * library straight out of the APK and reports the *container* path for every
 * library it backs, so `base.apk` is shared by the whole `lib/<abi>/` directory
 * and a path alone can no longer identify an image. A bare file keeps the
 * trivial window [0, UINT64_MAX) and its offsets already are image offsets.
 */
struct RuntimeImageTarget {
    std::string path;
    uint64_t view_begin = 0;
    uint64_t view_end = UINT64_MAX;
};

struct RuntimeContainerProbe {
    std::string path;
    uint64_t inode = 0;
    std::optional<std::pair<uint64_t, uint64_t>> entry;
    uint64_t retry_at_ns = 0;
};

constexpr size_t kRuntimeContainerProbeLimit = 8;
// Both callers hold madvise_guard_mutex. ZIP lookup also returns an empty
// result on read failure, so only a found entry survives for the cache lifetime.
std::vector<RuntimeContainerProbe> runtime_container_probes;

std::optional<std::pair<uint64_t, uint64_t>> runtime_container_entry(
    std::string_view path, uint64_t inode, uint64_t now_ns) {
    auto cached = std::ranges::find_if(runtime_container_probes, [&](const auto &probe) {
        return probe.path == path && probe.inode == inode;
    });
    if (cached == runtime_container_probes.end()) {
        if (runtime_container_probes.size() >= kRuntimeContainerProbeLimit) {
            // A late executable mapping must get a probe even when preloads
            // occupied all of the cache entries during startup.
            runtime_container_probes.erase(runtime_container_probes.begin());
        }
        runtime_container_probes.push_back({std::string(path), inode, {}});
        cached = std::prev(runtime_container_probes.end());
    }
    if (cached->entry || now_ns < cached->retry_at_ns) return cached->entry;
    cached->entry = nhk::zip_stored_entry(cached->path, "libhyper_os_flutter.so");
    const uint64_t delay_ns = 5000000000ULL;
    cached->retry_at_ns = now_ns <= UINT64_MAX - delay_ns ? now_ns + delay_ns : UINT64_MAX;
    return cached->entry;
}

/**
 * Find the runtime image in one inventory.
 *
 * Layer 1 is the library mapped under its own name, which is also everything a
 * firmware with `extractNativeLibs=true` produces. Layer 2 is the container
 * mapping described by [RuntimeImageTarget]; it is tried second because a
 * transient preload copy of the same library can be mapped at the same time,
 * and the file that carries the library's own name is the better answer when
 * both exist. Returns nothing when neither is present.
 *
 * Measured on device (Android 17, `extractNativeLibs=false`): on a cold launcher
 * start the vendor's preload copy of `/system_ext/lib64/libhyper_os_flutter.so`
 * was mapped for a few milliseconds only - one pass saw its four segments, the
 * scan seven milliseconds later did not, and the engine's own mappings showed up
 * about four seconds in, backed by stored `base.apk` entries (window 0x710000).
 * Layer 1 alone would have installed nothing on that start; Layer 2 is what
 * makes the guard reachable at all. Layer 1 still leads, because when the copy
 * does persist it is a real engine image - and a record bound to a copy that
 * disappears afterwards is repaired by the generation check, which is exactly
 * what it exists for.
 */
// A dlclosed system preload can leave only a read-only RELRO/tail mapping.
// Its pathname still matches, but its first byte is NOT an ELF header. Do not
// let that remnant shadow the live APK-backed runtime for the process lifetime.
bool runtime_candidate_loaded(const std::vector<nhk::FileMapping> &all,
    const RuntimeImageTarget &target) {
    for (const auto &header : all) {
        if (nhk::strip_deleted(header.path) != target.path
            || header.file_offset != target.view_begin || header.writable
            || header.end - header.begin < 16 * 1024) continue;
        for (const auto &code : all) {
            if (nhk::strip_deleted(code.path) == target.path && code.executable
                && code.file_offset >= target.view_begin && code.file_offset < target.view_end
                && code.device_major == header.device_major
                && code.device_minor == header.device_minor && code.inode == header.inode)
                return true;
        }
    }
    return false;
}

std::optional<RuntimeImageTarget> identify_runtime_image(
    const std::vector<nhk::FileMapping> &all, uint64_t now_ns) {
    for (const auto &mapping : all) {
        if (!flutter_runtime_path(mapping.path)) continue;
        RuntimeImageTarget target{
            std::string(nhk::strip_deleted(mapping.path)), 0, UINT64_MAX};
        if (runtime_candidate_loaded(all, target)) return target;
    }
    std::vector<std::pair<std::string_view, uint64_t>> checked;
    for (const auto &mapping : all) {
        // A resource-only APK cannot be the executable Flutter image.
        if (!mapping.executable || mapping.writable || !mapping.inode) continue;
        const auto path = nhk::strip_deleted(mapping.path);
        const auto key = std::pair{path, mapping.inode};
        if (!path.ends_with(".apk") || std::ranges::find(checked, key) != checked.end()) continue;
        const bool launcher_apk = path.find("/com.miui.home") != std::string_view::npos;
        if (!launcher_apk && checked.size() >= kRuntimeContainerProbeLimit) continue;
        checked.push_back(key);
        const auto entry = runtime_container_entry(path, mapping.inode, now_ns);
        if (!entry) continue;
        const uint64_t begin = page_down(entry->first);
        const uint64_t end = page_up(entry->first + entry->second);
        RuntimeImageTarget target{std::string(path), begin, end};
        if (runtime_candidate_loaded(all, target)) return target;
    }
    return std::nullopt;
}

/**
 * One target image's own mapping inventory, or nothing when it could not be
 * determined at all.
 *
 * Offsets are rebased on the view start, so `begin - file_offset` is the load
 * bias for every mapping - the identity the GOT records are verified against
 * (`begin - file_offset == load_base`). An unrebased container offset would make
 * that comparison fail for every mapping but the first.
 *
 * The two failure modes must stay distinguishable, because the maintenance pass
 * draws opposite conclusions from them:
 *
 * - an **empty** list means the image genuinely has no mapping right now, so
 *   the recorded generation is gone and the record may be dropped;
 * - **nothing** means "unknown" - `/proc/self/maps` was unreadable or the scan
 *   hit its budget. Treating that as an unload would discard a record whose GOT
 *   slots may still hold the replacement, and the next install would then
 *   refuse the symbol (expected == replacement) with the healthy record already
 *   lost. Unrecoverable by construction, so it must never happen.
 */
std::optional<std::vector<nhk::ExecutableMapping>> runtime_mappings(
    const std::vector<nhk::FileMapping> &mappings,
    const RuntimeImageTarget &target) {
    std::vector<nhk::ExecutableMapping> result;
    for (const auto &mapping : mappings) {
        if (nhk::strip_deleted(mapping.path) != target.path) continue;
        if (mapping.file_offset < target.view_begin
            || mapping.file_offset >= target.view_end) continue;
        if (result.size() >= nhk::kMaxExecutableMappings) return {};
        result.push_back({mapping.begin, mapping.end,
            mapping.file_offset - target.view_begin, mapping.device_major,
            mapping.device_minor, mapping.inode, target.view_begin});
    }
    std::ranges::sort(result, {}, &nhk::ExecutableMapping::begin);
    return result;
}

// The image the recorded GOT slots belong to, captured at install time. Kept so
// the maintenance pass verifies the record against the *same* identity it was
// created from - re-identifying would follow the rules to a different answer if
// a preload copy of the library appeared meanwhile. Cleared together with the
// hook record; never cleared while a record still exists.
bool read_runtime_inventory(std::vector<nhk::FileMapping>& all, std::string& text) {
    std::ifstream input("/proc/self/maps"); if (!input) return false;
    std::string candidate; std::array<char,4096> chunk{};
    while (input) {
        input.read(chunk.data(),chunk.size()); const size_t n=input.gcount();
        if (n>2*1024*1024-candidate.size()) return false;
        candidate.append(chunk.data(),n);
    }
    if (!input.eof() || input.bad()) return false;
    std::istringstream parsed(candidate); all=nhk::parse_file_mappings(parsed);
    text=std::move(candidate); return true;
}

std::optional<RuntimeImageTarget> g_madvise_target;
std::vector<home_runtime::ImportBinding> g_madvise_bindings;

/**
 * Drop the guarded-slot record together with the generation it belongs to.
 *
 * The two are one fact split in half: a record whose identity is gone can no
 * longer validate its slots, and an identity with no record has nothing left to
 * validate. Releasing them apart is exactly how a stale record survives a remap
 * and then "proves" stability against the wrong image.
 */
void release_madvise_record() {
    g_madvise_hooks.clear();
    g_madvise_bindings.clear();
    g_madvise_target.reset();
}

bool read_pointer_safely(uintptr_t slot, const void *&value) {
    return safe_read(slot,
        std::span<std::byte>(reinterpret_cast<std::byte *>(&value), sizeof(value)));
}

/**
 * Register the pages a patch range will touch with the page-lifetime policy.
 * Both the first and the last byte can fall on different pages; every page in
 * between must be registered, and a full table refuses the range.
 */
bool protect_patch_range(uintptr_t address, size_t bytes) {
    return home_madvise_protect_range(address, bytes, false);
}

/**
 * Re-verify the guard against the live slots, per image generation.
 *
 * The distinction that matters: an unreadable slot can mean "someone else took
 * it" or "this generation is gone". Only the target's own mapping identity can
 * tell them apart, and only the second case may be followed by a fresh install
 * on the new generation. Log lines are deduplicated per outcome - a maintenance
 * pass runs four times a second and must not flood the buffer.
 */
void maintain_madvise_guard() {
    if (g_madvise_hooks.empty()) return;
    // 0 none, 1 remapped, 2 foreign, 3 rearm, 4 residual cleared,
    // 5 residual kept, 6 inventory unavailable.
    static uint32_t logged_outcome = 0;
    std::vector<nhk::FileMapping> all; std::string maps_text;
    std::optional<std::vector<nhk::ExecutableMapping>> current;
    if (read_runtime_inventory(all,maps_text) && g_madvise_target)
        current = runtime_mappings(all, *g_madvise_target);
    if (!current) {
        // "Unknown" is not "gone": an unreadable or over-budget scan proves
        // nothing about the library. Postpone the pass and keep the record - the
        // slots may still hold the replacement, and dropping the record would
        // make that state unrecoverable.
        if (logged_outcome != 6) {
            logged_outcome = 6;
            __android_log_print(ANDROID_LOG_INFO, kTag,
                "madvise guard inventory unavailable; keeping the record and retrying");
        }
        return;
    }
    bool healthy = false;
    bool rearmable = false;
    bool foreign = false;
    bool generation_gone = false;
    bool residual_present = false;
    for (const auto& bound : g_madvise_bindings) {
        const auto source = nhk::source_at(*current, bound.plt_address, 16);
        std::array<uint32_t,4> words{}; std::vector<nhk::ReadRegion> regions;
        if (!source || *source != bound.plt_source
            || !safe_read(bound.plt_address,std::as_writable_bytes(std::span(words)))
            || words != bound.plt_words
            || !nhk::ParseReadableRanges(maps_text,bound.address,sizeof(void*),regions)
            || regions != bound.regions) generation_gone = true;
    }
    for (const auto &hook : g_madvise_hooks) {
        if (!hook.identity_present(*current)) {
            generation_gone = true;
            continue;
        }
        if (hook.partial) {
            residual_present = true;
            continue;
        }
        switch (hook.health([](uintptr_t slot, const void *&value) {
                    return read_pointer_safely(slot, value);
                })) {
            case nhk::GotHook<>::State::healthy: healthy = true; break;
            case nhk::GotHook<>::State::rearmable: rearmable = true; break;
            case nhk::GotHook<>::State::foreign: foreign = true; break;
            case nhk::GotHook<>::State::empty: break;
        }
    }

    if (generation_gone) {
        // The library was remapped or unloaded: the recorded addresses belong to
        // a generation that no longer exists. Never write them, keep the forward
        // target published (a call already inside the replacement still returns
        // through it), and let the next install pass discover the new one.
        if (logged_outcome != 1) {
            logged_outcome = 1;
            nhk::android_diagnostics::emit("home.dock.madvise","Dock 页保护","NATIVE_GOT","GENERATION_CHANGED","IMAGE_GENERATION","GENERATION_CHANGED",std::to_string(g_madvise_diagnostic_epoch),"Existing maintenance proved that the recorded image generation disappeared; no old address written");
            __android_log_print(ANDROID_LOG_INFO, kTag,
                "madvise guard generation changed; rediscovering the runtime image");
        }
        release_madvise_record();
        madvise_guard_state.store(0U, std::memory_order_release);
        return;
    }
    if (residual_present) {
        // A residue may only be dropped once every recorded slot is back to the
        // original pointer *and* every page it captured protection for holds the
        // bits captured before the first write. The pointer test alone is not
        // enough: the write path stores the value and only then restores the
        // page, so a page can be left writable while its slot already reads as
        // the original. Releasing the record there would let the next install
        // capture RW as "the original" and leave the RELRO page permanently
        // writable.
        bool slots_restored = true;
        bool protections_ok = true;
        for (const auto &hook : g_madvise_hooks) {
            if (!hook.partial) continue;
            for (size_t i = 0; i < hook.slot_count; ++i) {
                const void *value = nullptr;
                if (!read_pointer_safely(hook.slots[i], value) || value != hook.expected) {
                    slots_restored = false;
                }
            }
            if (!nhk::protections_restored(hook)) protections_ok = false;
        }
        if (slots_restored && !protections_ok) {
            // The pointers are home; only the permission is wrong. Re-apply the
            // captured bits - never re-sample them, since the current ones are
            // exactly what cannot be trusted.
            for (const auto &hook : g_madvise_hooks) {
                if (hook.partial) (void)nhk::reapply_protections(hook);
            }
            protections_ok = true;
            for (const auto &hook : g_madvise_hooks) {
                if (hook.partial && !nhk::protections_restored(hook)) {
                    protections_ok = false;
                }
            }
        }
        if (slots_restored && protections_ok) {
            if (logged_outcome != 4) {
                logged_outcome = 4;
                __android_log_print(ANDROID_LOG_INFO, kTag,
                    "madvise guard residue cleared; slots and page protections are original");
            }
            release_madvise_record();
            madvise_guard_state.store(0U, std::memory_order_release);
        } else if (logged_outcome != 5) {
            // Keep the record: it is the only thing that still knows the true
            // original protection, so it must survive until it can be applied.
            logged_outcome = 5;
            __android_log_print(ANDROID_LOG_WARN, kTag,
                "madvise guard residue retained; slots_restored=%d protections_restored=%d",
                slots_restored ? 1 : 0, protections_ok ? 1 : 0);
        }
        return;
    }
    if (foreign) {
        // The generation is still mapped but the slot is not ours any more:
        // leave it alone, keep the forward target, and stop trying.
        if (logged_outcome != 2) {
            logged_outcome = 2;
            nhk::android_diagnostics::emit("home.dock.madvise","Dock 页保护","NATIVE_GOT","DEGRADED","GOT_HEALTH","FOREIGN_MODIFICATION",std::to_string(g_madvise_diagnostic_epoch),"Existing GOT health check observed third-party takeover; original policy retained");
            __android_log_print(ANDROID_LOG_WARN, kTag,
                "madvise guard slot taken over by a third party; leaving it alone");
        }
        madvise_guard_state.store(4U, std::memory_order_release);
        return;
    }
    if (rearmable && !healthy) {
        // Every slot is back to the original pointer (page refill, remap):
        // a fresh install pass is safe again.
        if (logged_outcome != 3) {
            logged_outcome = 3;
            nhk::android_diagnostics::emit("home.dock.madvise","Dock 页保护","NATIVE_GOT","DEGRADED","GOT_HEALTH","HOOK_LOST",std::to_string(g_madvise_diagnostic_epoch),"Existing GOT health check observed original pointers; existing recovery policy retained");
            __android_log_print(ANDROID_LOG_INFO, kTag,
                "madvise guard slots returned to original; re-arming");
        }
        release_madvise_record();
        madvise_guard_state.store(0U, std::memory_order_release);
    }
}

/**
 * Report why the guard is still pending, once per distinct reason.
 *
 * The pass runs four times a second, so a log per attempt would flood the
 * buffer - that is why the retry budget exists. But the budget alone made the
 * whole subsystem unobservable: "the runtime is not loaded yet" and "the path
 * never matches the inventory" both leave state 0 behind with no attempt
 * consumed and no line in the log, and the two call for opposite responses.
 * Each reason is therefore reported exactly once, keyed separately from the
 * rendered detail so a changing count (say, the inventory size) cannot turn one
 * state into a stream of lines.
 */
void report_guard_pending(const std::string &key, const std::string &detail) {
    if (!claim_report("guard|" + key)) return;
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "madvise guard pending: %s", detail.c_str());
}

void maybe_install_madvise_guard_locked(bool first_render = false) {
    // The generation check walks /proc/self/maps, which is not free. The guard settles once and
    // is re-checked every ~40 passes (tens of seconds) instead of every fourth pass.
    static std::atomic<uint32_t> maintain_tick{0};
    if (!first_render && maintain_tick.fetch_add(1, std::memory_order_relaxed) % 40U == 0U) {
        maintain_madvise_guard();
    }
    static uint64_t retry_at_ns = 0;
    static unsigned pending_failures = 0;
    const uint64_t now_ns = monotonic_now_ns();
    const uint32_t state = madvise_guard_state.load(std::memory_order_acquire);
    if (!first_render && state == 0U && now_ns && now_ns < retry_at_ns) return;
    if (state == 1U || state == 2U || state == 4U) return; // Settled (or residual).
    uint32_t expected = 0;
    if (!madvise_guard_state.compare_exchange_strong(expected, 3U,
            std::memory_order_acq_rel)) {
        return; // Another pass is installing right now.
    }
    // Two kinds of "not installed", and the budget only makes sense for one.
    //
    // `give_up` is for a *settled* answer: the library is here and the guard
    // cannot be built from it (its image is over budget, its ELF does not
    // parse). Retrying those forever would burn a pass every 250 ms for nothing.
    //
    // `stay_pending` is for "not yet": the image is mid-load, so its mappings
    // are still appearing one by one and a snapshot taken now is incomplete. The
    // APK-backed case made this concrete - the first pass found the stored entry
    // but the executable segment was not mapped yet, and a budget spent on "not
    // yet" ends in a permanent give-up seconds before the library is usable.
    // These cost no attempt; each reason still logs once.
    const auto give_up = [&](const char *reason) {
        report_guard_pending(reason, reason);
        const uint32_t attempt = madvise_guard_attempts.fetch_add(1) + 1;
        if (attempt >= kMadviseGuardMaxAttempts) {
            __android_log_print(ANDROID_LOG_WARN, kTag,
                "madvise guard unavailable after %u attempts: %s; protected hooks remain stock",
                attempt, reason);
            madvise_guard_state.store(2U, std::memory_order_release);
        } else {
            // Settled but failed this time; another pass may still succeed.
            madvise_guard_state.store(0U, std::memory_order_release);
        }
    };
    const auto defer_pending = [&](const std::string &key, const std::string &detail) {
        if (!first_render) {
            if (pending_failures < 6) ++pending_failures;
            const uint64_t delay = std::min<uint64_t>(1ULL << pending_failures, 60) * 1000000000ULL;
            retry_at_ns = now_ns && now_ns <= UINT64_MAX - delay ? now_ns + delay : 0;
        }
        report_guard_pending(key, detail);
        madvise_guard_state.store(0U, std::memory_order_release);
    };
    const auto stay_pending = [&](const char *reason) {
        defer_pending(reason, reason);
    };

    std::vector<nhk::FileMapping> all; std::string maps_text;
    if (!read_runtime_inventory(all,maps_text)) {
        stay_pending("cannot read runtime inventory"); return;
    }
    // Which image do the recorded GOT slots belong to? With
    // `extractNativeLibs=false` the kernel reports the APK path for the runtime's
    // mappings, so matching on "libhyper_os_flutter.so" alone only ever finds the
    // vendor's transient preload copy - which the spawner dlcloses moments later.
    const auto target = identify_runtime_image(all, now_ns);
    if (!target) {
        // Not loaded yet: stay pending and spend no attempt. The runtime may be
        // dlopen'd seconds after the launcher starts, and a budget consumed by
        // "not yet" would end in a permanent give-up before it ever appears.
        defer_pending("runtime-not-mapped",
            "runtime not mapped across " + std::to_string(all.size())
                + " file mapping(s)");
        return;
    }
    // Stable-snapshot discipline, measured on the *target's own* mappings: the
    // Dart image's inventory says nothing about this library, so comparing it
    // would validate the wrong thing entirely. An absent inventory ("unreadable")
    // and an empty one ("no mapping left") are both unusable here, and the check
    // below refuses the pass instead of guessing which one it was.
    const auto flutter_before = runtime_mappings(all, *target);
    // Stage 1: the ELF header and program header table. They live in the first
    // mapping of the file, so read that one's head - not "the first executable
    // mapping", whose first byte is not the header at all.
    const nhk::FileMapping *header_map = nullptr;
    for (const auto &mapping : all) {
        if (nhk::strip_deleted(mapping.path) != target->path) continue;
        if (mapping.file_offset < target->view_begin
            || mapping.file_offset >= target->view_end) {
            continue;
        }
        if (header_map == nullptr || mapping.file_offset < header_map->file_offset) {
            header_map = &mapping;
        }
    }
    if (header_map == nullptr) {
        defer_pending("runtime-window-empty",
            "no mapping inside the runtime window of " + target->path);
        return;
    }
    if (header_map->end - header_map->begin < kGuardHeaderBytes) {
        give_up("runtime header mapping shorter than a page");
        return;
    }
    std::array<std::byte, kGuardHeaderBytes> head{};
    if (!safe_read(header_map->begin, std::span<std::byte>(head))) {
        stay_pending("runtime header unreadable this pass");
        return;
    }
    const auto segments = nhk::elf::parse_program_segments(std::span<const std::byte>(head));
    if (!segments) {
        stay_pending("runtime program headers rejected");
        return;
    }
    // The window matters: an APK carries several libraries, so the target's
    // mappings can only be told apart from its neighbours by the byte range its
    // stored entry occupies.
    // The live runtime may use shared RELRO at a different address from its
    // text/data load bias. Read immutable ELF metadata from its exact backing
    // entry, then follow that exact symbol's live PLT reference and verify its
    // data VMA. A shared RELRO template alone does not prove a used import.
    const uint64_t needed = [&] {
        uint64_t end = 0;
        for (const auto& segment : *segments)
            if (segment.type == nhk::elf::kProgramTypeLoad)
                end = std::max(end, segment.vaddr + segment.memsz);
        return end;
    }();
    if (!needed || needed > kGuardImageBudgetBytes) {
        give_up("image exceeds the snapshot budget"); return;
    }
    std::ifstream file(target->path, std::ios::binary);
    if (!file) { stay_pending("runtime backing file unreadable"); return; }
    std::vector<std::byte> snapshot(static_cast<size_t>(needed), std::byte{0});
    for (const auto& segment : *segments) {
        if (segment.type != nhk::elf::kProgramTypeLoad || !segment.filesz) continue;
        if (segment.vaddr > needed || segment.filesz > needed - segment.vaddr
            || nhk::add_overflows(target->view_begin, segment.offset)
            || target->view_begin + segment.offset > uint64_t(std::numeric_limits<std::streamoff>::max())
            || target->view_begin + segment.offset >= target->view_end
            || segment.filesz > target->view_end - (target->view_begin + segment.offset)) {
            give_up("runtime segment snapshot bounds rejected"); return;
        }
        file.seekg(static_cast<std::streamoff>(target->view_begin + segment.offset));
        for (uint64_t at = 0; at < segment.filesz;) {
            const size_t count = std::min<uint64_t>(65536, segment.filesz - at);
            file.read(reinterpret_cast<char*>(snapshot.data() + segment.vaddr + at), count);
            if (!file) { stay_pending("runtime backing segment incomplete"); return; }
            at += count;
        }
    }
    if (snapshot.size() < head.size() || !std::equal(head.begin(), head.end(), snapshot.begin())) {
        stay_pending("runtime mapped/file headers disagree"); return;
    }
    const auto image = nhk::elf::ElfImage::make_with_segments(
        header_map->begin, std::span<const std::byte>(snapshot), *segments);
    if (!image) { give_up("runtime backing ELF rejected"); return; }
    const auto imports = home_runtime::bind_imports(*image, std::span<const std::byte>(snapshot),
        all, maps_text, *segments, target->path, target->view_begin, target->view_end,
        *header_map, [](uintptr_t pc, std::array<uint32_t,4>& words) {
            return safe_read(pc,std::as_writable_bytes(std::span(words)));
        });
    if (!imports) { stay_pending("runtime import backing ownership unresolved"); return; }
    std::vector<nhk::FileMapping> after; std::string after_text;
    if (!read_runtime_inventory(after,after_text)) {
        stay_pending("runtime inventory unavailable after snapshot"); return;
    }
    const auto flutter_after = runtime_mappings(after,*target);
    if (!flutter_before || flutter_before->empty() || !flutter_after
        || *flutter_before != *flutter_after) {
        stay_pending("runtime mappings changed during the snapshot"); return;
    }
    for (const auto& bound : imports->bindings) {
        std::array<uint32_t,4> words{}; std::vector<nhk::ReadRegion> regions;
        if (!safe_read(bound.plt_address,std::as_writable_bytes(std::span(words)))
            || words != bound.plt_words
            || !nhk::ParseReadableRanges(after_text,bound.address,sizeof(void*),regions)
            || regions != bound.regions) {
            stay_pending("runtime live import changed during snapshot"); return;
        }
    }
    nhk::ImageIdentity identity;
    identity.device_major = header_map->device_major;
    identity.device_minor = header_map->device_minor;
    identity.inode = header_map->inode;
    identity.load_base = header_map->begin;

    // Preserve the callable existing import chain, including another module's
    // guard. The exact live PLT proves this is the used import, not a template.
    for (const auto& bound : imports->bindings) {
        const void* live = nullptr; std::vector<nhk::ReadRegion> callable;
        if (!read_pointer_safely(bound.address,live) || !live
            || live == reinterpret_cast<void*>(hyperceiler_guarded_madvise)
            || !nhk::ParseReadableRanges(after_text,reinterpret_cast<uintptr_t>(live),4,callable)
            || callable.size()!=1 || callable[0].permissions[2]!='x') {
            give_up("runtime madvise forwarding entry is not executable"); return;
        }
    }
    std::vector<nhk::GotHook<>> installed;
    std::vector<nhk::GotHook<>> residual;
    bool rollback_clean = true;
    const bool installed_ok = nhk::install_madvise_guard(*imports,
        [](uintptr_t slot, const void *&value) {
            return read_pointer_safely(slot, value);
        },
        reinterpret_cast<void *>(hyperceiler_guarded_madvise),
        // Published before the slot is replaced: once the GOT points at the
        // replacement, its forwarding target is already visible.
        [](void *original) {
            g_real_madvise.store(original, std::memory_order_release);
        },
        installed, &rollback_clean, identity, &residual);
    if (!installed_ok) {
        if (!rollback_clean && !residual.empty()) {
            // Slots may still hold the replacement. Keep the record (so the
            // state stays visible and repairable) and keep the forward target:
            // a clean rollback does NOT prove nothing is executing the
            // replacement - a thread may already have loaded its address or be
            // inside it, still to read the forward target. Clearing it would
            // turn that call into a failure.
            __android_log_print(ANDROID_LOG_ERROR, kTag,
                "madvise guard rollback incomplete; %zu slot record(s) kept and "
                "forward target retained", residual.size());
            g_madvise_hooks = std::move(residual);
            // Kept as evidence *and* as the identity later passes validate
            // against - a residue without its generation cannot be repaired.
            g_madvise_target = *target;
            g_madvise_bindings = imports->bindings;
            madvise_guard_state.store(4U, std::memory_order_release);
            return;
        }
        // Nothing was left behind; the forward target is either untouched (never
        // published) or, if it was published, left as it is for the same
        // in-flight reason.
        give_up("madvise import missing or ambiguous");
        return;
    }
    g_madvise_hooks = std::move(installed);
    g_madvise_bindings = imports->bindings;
    // Bind the record to the exact image generation it was read from: every
    // later maintenance pass validates the slots against this identity.
    g_madvise_target = *target;
    // Naming the source is what tells the two identification layers apart in the
    // field: window=0 is a bare, file-named copy, any other window is a stored
    // entry inside a container. Without it the line only says "it worked".
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "madvise guard installed; %zu slot(s) protected from %s window=0x%llx",
        g_madvise_hooks.size(), target->path.c_str(),
        static_cast<unsigned long long>(target->view_begin));
    pending_failures = 0; retry_at_ns = 0;
    nhk::android_diagnostics::emit("home.dock.madvise","Dock 页保护","NATIVE_GOT","INSTALLED","GOT_INSTALL","INSTALL_OK",std::to_string(++g_madvise_diagnostic_epoch),"Existing GOT installer verified installation; execution/effect unverified");
    madvise_guard_state.store(1U, std::memory_order_release);
}

void maybe_install_madvise_guard() {
    std::lock_guard guard(madvise_guard_mutex);
    maybe_install_madvise_guard_locked();
}

bool maintain_dock_motion_hooks(bool force) noexcept {
    try {
        const bool healthy = maintain_dock_motion_hooks_impl(force);
        runtime_ready.store(healthy, std::memory_order_release);
        return healthy;
    } catch (...) {
        runtime_ready.store(false, std::memory_order_release);
        deactivate_dock_motion();
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "motion health check failed safely due to a native exception");
        return false;
    }
}

void pause_for(long nanoseconds) {
    timespec remaining{nanoseconds / 1000000000L, nanoseconds % 1000000000L};
    while (nanosleep(&remaining, &remaining) != 0 && errno == EINTR) {}
}

/*
 * Retry ladder for a launcher runtime this build cannot match.
 *
 * Failing to resolve is not the same kind of failure as failing to read. The resolve pass copies
 * every executable segment out of the image and pattern-scans that copy, which is tens of
 * megabytes of syscall-backed reads per attempt. Retrying it every two seconds forever is what
 * turns "following simply does not work on this launcher build" into a measurable battery drain:
 * the desktop keeps the scan running all day for a hook it is never going to install.
 *
 * So the pass keeps its fast cadence while it is making progress and backs off once it stops. It
 * is capped rather than stopped outright, because a launcher update can make the runtime matchable
 * again and nothing else in this process would ever restart the loop.
 */
long unresolved_retry_delay(unsigned consecutive_failures) {
    constexpr long kFirstNs = 2000000000L;
    constexpr long kCapNs = 60000000000L;
    long delay = kFirstNs;
    for (unsigned step = 1; step < consecutive_failures && delay < kCapNs; ++step) {
        delay *= 2;
    }
    return delay > kCapNs ? kCapNs : delay;
}

void *health_worker(void *) {
    // Named for field triage: this thread was identified by TID archaeology once, which cost far
    // more than the one line it takes to label it.
    (void)pthread_setname_np(pthread_self(), "hc-dock-health");
    /* Consecutive passes that could not bring a hook bank up; cleared by any healthy pass. */
    unsigned unresolved = 0;
    unsigned startup_passes = 0;
    for (;;) {
        // The page-lifetime policy must be settled before either the recents
        // bank or a layout registration can publish a patch range. This remains
        // independent of the glass preference.
        maybe_install_madvise_guard();
        const auto recent_revision=home_recent_bar::maintenance_revision();
        // Independent of the glass preference, on the existing health worker.
        home_recent_bar::maintain(hook_function,unhook_function,protect_patch_range);
        // Glass off skips motion discovery/repair. The guard call above still
        // covers independently registered layout code pages.
        if (!dock_motion_feature_active()) {
            unresolved = 0;
            home_recent_bar::wait_for_maintenance(5000000000L,recent_revision);
            continue;
        }
        /*
         * Drawable-desktop gate. While the panel sleeps or another app covers the launcher, no
         * patched call site can affect a visible frame. In either state the expensive health pass
         * has nothing to maintain, but this loop used to run it once a second anyway. On this
         * device a covered launcher spent 25-32 CPU ticks per 10 seconds in hc-dock-health.
         *
         * The state is asked of system_server (PowerManagerService lives there and the panel nodes
         * are root-only, so a native read is not an option). The query is a synchronous
         * IWindowManager transaction, which is what a maintenance pass already costs; while idle
         * the cadence below makes it one call every 30 s, so the cost rounds to nothing. The wake
         * latency is bounded by that same interval, and a dozing launcher draws nothing for a
         * missing patch to be visible in - the first interactive pass repairs before the desktop
         * can be laid out again.
         */
        (void)refresh_dock_screen_state();
        if (!dock_motion_screen_active() && startup_passes >= 3) {
            home_recent_bar::wait_for_maintenance(30000000000L,recent_revision);
            continue;
        }
        if (startup_passes < 3) ++startup_passes;
        const bool healthy = maintain_dock_motion_hooks(false);
        if (healthy) {
            unresolved = 0;
            // 1 s in the steady state. The pass itself is a handful of word reads (A1/A3), so the
            // cadence is no longer what the loop costs - it only bounds how long a kernel-restored
            // patch can stay missing.
            home_recent_bar::wait_for_maintenance(1000000000L,recent_revision);
            continue;
        }
        /*
         * A pass that could not install a bank just paid for a full image copy and a pattern scan,
         * and paying it again two seconds later changes nothing. Back off to a minute so an
         * unmatched launcher build costs a scan per minute instead of thirty.
         */
        if (unresolved < 1000U) ++unresolved;
        home_recent_bar::wait_for_maintenance(unresolved_retry_delay(unresolved),recent_revision);
    }
}

void *motion_worker_impl() {
    (void)pthread_setname_np(pthread_self(), "hc-dock-motion");
    if (!prepare_dock_motion()) {
        __android_log_print(ANDROID_LOG_WARN, kTag, "motion event channel unavailable");
        return nullptr;
    }
    pthread_t health;
    if (pthread_create(&health, nullptr, health_worker, nullptr) == 0) pthread_detach(health);
    else {
        __android_log_print(ANDROID_LOG_WARN, kTag, "motion health worker unavailable");
        return nullptr;
    }
    __android_log_print(ANDROID_LOG_INFO, kTag,
        "dynamic motion v35 transport starting independently of runtime discovery");
    // run_dock_motion() is a permanent service loop. If it ever returns, the launcher
    // would silently lose real-time motion for the rest of its life, because the only
    // remaining re-arm paths fire on rare one-shot events. Restart the transport
    // instead of letting this worker end and clearing `started`.
    for (;;) {
        run_dock_motion();
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "motion transport returned unexpectedly; restarting in 1s");
        pause_for(1000000000L);
    }
}

void *motion_worker(void *) {
    worker_alive.store(true, std::memory_order_release);
    try {
        void *result = motion_worker_impl();
        worker_alive.store(false, std::memory_order_release);
        started.store(false, std::memory_order_release);
        return result;
    } catch (...) {
        worker_alive.store(false, std::memory_order_release);
        runtime_ready.store(false, std::memory_order_release);
        started.store(false, std::memory_order_release);
        deactivate_dock_motion();
        __android_log_print(ANDROID_LOG_WARN, kTag,
            "motion worker stopped safely due to a native exception");
        return nullptr;
    }
}
} // namespace

bool revalidate_dock_motion_hooks() {
    return maintain_dock_motion_hooks(true);
}

uint32_t dock_native_motion_state() {
    uint32_t state = 0;
    if (started.load(std::memory_order_acquire)) state |= 1U;
    if (worker_alive.load(std::memory_order_acquire)) state |= 2U;
    if (runtime_ready.load(std::memory_order_acquire)) state |= 4U;
    return state;
}

void start_dock_native_motion(Hook hook, Unhook unhook) {
    if (nhk::home_safe_mode::decision().blocked || hook == nullptr || started.exchange(true)) return;
    hook_function = hook;
    unhook_function = unhook;
    // Register with the shared backend boundary so the slot host installs
    // through the same entry points the runtime documents.
    nhk::LsposedInlineBackend::instance().install_entries({hook, unhook});
    pthread_t thread;
    if (pthread_create(&thread, nullptr, motion_worker, nullptr) == 0) pthread_detach(thread);
    else {
        started.store(false, std::memory_order_release);
        __android_log_print(ANDROID_LOG_WARN, kTag, "motion worker unavailable");
    }
}
// The Dart image is now mapped, after a worker may have sampled an incomplete
// Flutter image. Give first layout one validated attempt without inheriting
// that pending deadline. Loader calls remain strictly nonblocking.
bool home_madvise_prepare_first_render(bool worker) {
    if (!worker && madvise_guard_state.load(std::memory_order_acquire) == 1U) return true;
    std::unique_lock guard(madvise_guard_mutex, std::try_to_lock);
    if (!guard.owns_lock()) {
        // An installer can be finishing on the motion thread while the
        // layout worker reaches the first frame. Only observe its result.
        return home_layout::await_existing_guard(worker, [&] {
            using Status = home_layout::GuardStatus;
            const auto state = madvise_guard_state.load(std::memory_order_acquire);
            if (state == 3U) return Status::installing;
            return state == 1U ? Status::published : Status::blocked;
        }, [&](auto budget) { return guard.try_lock_for(budget); });
    }
    if (madvise_guard_state.load(std::memory_order_acquire) == 1U) return true;
    maybe_install_madvise_guard_locked(true);
    return madvise_guard_state.load(std::memory_order_acquire) == 1U;
}

// Only state 1 authorizes registration. First render has already attempted
// preparation, so each slot only checks and registers under a nonblocking lock.
bool home_madvise_protect_range(uintptr_t address, size_t bytes, bool first_render) {
    if (bytes == 0 || nhk::add_overflows(address, bytes)) return false;
    std::unique_lock guard(madvise_guard_mutex, std::defer_lock);
    if (first_render) {
        if (!guard.try_lock()) return false;
    } else {
        guard.lock();
        maybe_install_madvise_guard_locked();
    }
    if (madvise_guard_state.load(std::memory_order_acquire) != 1U) return false;
    const uint64_t page = host_page_size();
    const uintptr_t first = static_cast<uintptr_t>(page_down(address));
    const uintptr_t last = static_cast<uintptr_t>(page_down(address + bytes - 1));
    for (uintptr_t current = first; current <= last; current += page) {
        if (!nhk::add_protected_page(current)) return false;
        if (current > UINTPTR_MAX - page) break; // Defensive: no wrap-around loop.
    }
    return true;
}
