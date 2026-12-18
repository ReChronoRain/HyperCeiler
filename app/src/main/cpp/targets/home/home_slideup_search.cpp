/* SPDX-License-Identifier: AGPL-3.0-or-later */
// Native slide-up global search for the HyperOS 4 launcher 8.01
// (RELEASE-8.01.03.1036, arm64-v8a). See home_slideup_search.h.
//
// The Dart AOT snapshot is mapped straight from the launcher APK, so the hook
// target is located through /proc/self/maps instead of dl_iterate_phdr. The
// trampoline follows the Dart ABI (x15 is the stack, x9-x11 and NZCV are
// preserved). All trampoline state is hidden from the module's
// exported symbol table.
//
// Ported from https://github.com/carexdk/miui-launcher-slideup-search (v1.0.0).

#include "home_slideup_search.h"

#include <android/log.h>
#include <cerrno>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <iterator>
#include <link.h>
#include <string>
#include <string_view>
#include <sys/mman.h>
#include <time.h>
#include <unistd.h>

#define LOG_TAG "HyperCeiler.SlideUpSearch"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)


namespace {

constexpr char kLauncherProcess[] = "com.miui.home";
constexpr uint32_t kNop = 0xD503201Fu;

// RELEASE-8.01.03.1036-261123-12141725-R (versionCode 801031036), arm64-v8a.
// Offsets are virtual addresses inside libapp.so. Every site is checked
// against `expected` before writing and refuses the whole build on mismatch.
struct PatchSite {
    const char *name;
    uint64_t offset;
    uint32_t expected;
    uint32_t replacement;
};

constexpr PatchSite kSites[] = {
    // 1. OverlayGetxController.initInternationalCenterController:
    //   tbnz w0, #4, 0x166ef14   ; if (isChineseRom) return; (skip registration)
    // -> nop, so the content-center swipe controller is registered on CN builds.
    {"initInternationalCenterController.region", 0x166ee58u, 0x372005E0u, kNop},

    // 2. InternationalContentCenterSwipeController._canShowEffect:
    //   tbz w0, #4, 0x16de850    ; if (!isChineseRom) continue; else return false
    // -> b 0x16de850, so the region gate always falls through.
    {"_canShowEffect.region", 0x16de83cu, 0x362000A0u, 0x14000005u},

    // 3. _LauncherOverlayWidgetState._buildContent:
    //   tbnz w0, #4, 0x166d9fc   ; if (isChineseRom) skip building the slide-up action
    // -> nop, so CN builds the same slide-up action object as non-CN.
    {"_buildContent.region", 0x166d9a8u, 0x372002A0u, kNop},

    // 4. InternationalContentCenter.openBySlideUp:
    //   tbz w0, #4, 0x1e24630    ; if (isChineseRom) return false;
    // -> b 0x1e24630
    {"openBySlideUp.region", 0x1e24624u, 0x36200060u, 0x14000003u},

    // 5. InternationalContentCenter.openSearchBySlideUp:
    //   tbz w0, #4, 0x1e24814    ; if (isChineseRom) return false;
    // -> b 0x1e24814
    {"openSearchBySlideUp.region", 0x1e24808u, 0x36200060u, 0x14000003u},
};

constexpr size_t kSiteCount = std::size(kSites);

// Release trigger. The overlay-drag machinery in the Rust runtime only opens an
// overlay that is backed by a connected overlay service; on the CN build the
// swipe-up overlay closes again on release. Instead of relying on that
// handshake, hook InternationalContentCenterSwipeController.onTouchEvent (only
// this controller implements it) and, when the event is a pointer-up, invoke
// the launcher's slide-up entry closure directly. The closure resolves the
// search activity and starts it through the launcher's own OpenSearchUtil path.
constexpr uint64_t kTouchEventOffset = 0x1117144ULL;
constexpr uint64_t kOpenBySlideUpClosureOffset = 0x166daa0ULL;

}  // namespace

extern "C" {

// All trampoline state is hidden from the module's exported symbol table and
// uses a feature-specific prefix so it cannot collide with other targets.
__attribute__((visibility("hidden"))) void *hc_slideup_touch_original = nullptr;
__attribute__((visibility("hidden"))) void *hc_slideup_trigger_closure = nullptr;
__attribute__((visibility("hidden"))) uintptr_t hc_slideup_saved_x15 = 0;
__attribute__((visibility("hidden"))) int hc_slideup_pending_trigger = 0;
__attribute__((visibility("hidden"))) int hc_slideup_trigger_count = 0;
void hc_slideup_log_trigger(void);
void hc_slideup_touch_entry(void);

// Called from the trampoline after the slide-up closure returns.
void hc_slideup_log_trigger(void) {
    int count = __atomic_add_fetch(&hc_slideup_trigger_count, 1, __ATOMIC_RELAXED);
    LOGI("slide-up triggered: closure returned (count=%d)", count);
}

}  // extern "C"

__asm__(
    ".text\n"
    ".p2align 4\n"
    ".global hc_slideup_touch_entry\n"
    ".hidden hc_slideup_touch_entry\n"
    ".type hc_slideup_touch_entry, %function\n"
    "hc_slideup_touch_entry:\n"
    "  stp x29, x30, [x15, #-16]!\n"
    "  stp x9, x10, [x15, #-16]!\n"
    "  mrs x9, nzcv\n"
    "  stp x9, x11, [x15, #-16]!\n"
    "  adrp x16, hc_slideup_pending_trigger\n"
    "  mov w17, #0\n"
    "  str w17, [x16, :lo12:hc_slideup_pending_trigger]\n"
    "  cbz w2, 2f\n"
    "  tbz w2, #0, 2f\n"
    "  ldr w4, [x2, #-1]\n"
    "  lsr w4, w4, #12\n"
    "  mov w5, #0x19b4\n"
    "  cmp w4, w5\n"
    "  b.eq 1f\n"
    "  mov w5, #0x1cb1\n"
    "  cmp w4, w5\n"
    "  b.ne 2f\n"
    "1:\n"
    "  mov w17, #1\n"
    "  str w17, [x16, :lo12:hc_slideup_pending_trigger]\n"
    "2:\n"
    "  adrp x16, hc_slideup_touch_original\n"
    "  ldr x16, [x16, :lo12:hc_slideup_touch_original]\n"
    "  cbz x16, 3f\n"
    "  blr x16\n"
    "3:\n"
    "  stp x0, x1, [x15, #-16]!\n"
    "  adrp x16, hc_slideup_pending_trigger\n"
    "  ldr w17, [x16, :lo12:hc_slideup_pending_trigger]\n"
    "  cbz w17, 4f\n"
    "  mov w17, #0\n"
    "  str w17, [x16, :lo12:hc_slideup_pending_trigger]\n"
    "  adrp x16, hc_slideup_trigger_closure\n"
    "  ldr x16, [x16, :lo12:hc_slideup_trigger_closure]\n"
    "  cbz x16, 4f\n"
    "  blr x16\n"
    "  adrp x16, hc_slideup_saved_x15\n"
    "  str x15, [x16, :lo12:hc_slideup_saved_x15]\n"
    "  bl hc_slideup_log_trigger\n"
    "  adrp x16, hc_slideup_saved_x15\n"
    "  ldr x15, [x16, :lo12:hc_slideup_saved_x15]\n"
    "4:\n"
    "  ldp x0, x1, [x15], #16\n"
    "  ldp x9, x11, [x15], #16\n"
    "  msr nzcv, x9\n"
    "  ldp x9, x10, [x15], #16\n"
    "  ldp x29, x30, [x15], #16\n"
    "  ret\n"
    ".size hc_slideup_touch_entry, .-hc_slideup_touch_entry\n"
);

namespace {

void read_cmdline(char *out, size_t cap) {
    if (out == nullptr || cap == 0) return;
    out[0] = '\0';
    std::ifstream file("/proc/self/cmdline", std::ios::binary);
    if (!file.is_open()) return;
    file.read(out, static_cast<std::streamsize>(cap - 1));
    const std::streamsize got = file.gcount();
    if (got > 0) {
        out[static_cast<size_t>(got)] = '\0';
    }
}

bool is_launcher_process(const char *name) {
    if (name == nullptr || name[0] == '\0') return false;
    constexpr std::string_view kPrefix(kLauncherProcess);
    const std::string_view proc(name);
    if (proc == kPrefix) return true;
    return proc.size() > kPrefix.size() &&
           proc.substr(0, kPrefix.size()) == kPrefix &&
           proc[kPrefix.size()] == ':';
}

struct MapEntry {
    uintptr_t start = 0;
    uintptr_t end = 0;
    uint64_t offset = 0;
    std::string perms;
    std::string path;
};

bool parse_hex_u64(std::string_view sv, uint64_t *out) {
    if (sv.empty() || out == nullptr) return false;
    uint64_t value = 0;
    for (const char ch : sv) {
        uint64_t digit = 0;
        if (ch >= '0' && ch <= '9') {
            digit = static_cast<uint64_t>(ch - '0');
        } else if (ch >= 'a' && ch <= 'f') {
            digit = static_cast<uint64_t>(ch - 'a' + 10);
        } else if (ch >= 'A' && ch <= 'F') {
            digit = static_cast<uint64_t>(ch - 'A' + 10);
        } else {
            return false;
        }
        if (value > (UINT64_MAX >> 4)) return false;
        value = (value << 4) | digit;
    }
    *out = value;
    return true;
}

std::string_view consume_token(std::string_view *sv) {
    while (!sv->empty() && (sv->front() == ' ' || sv->front() == '\t')) {
        sv->remove_prefix(1);
    }
    if (sv->empty()) return {};
    size_t pos = 0;
    while (pos < sv->size() && (*sv)[pos] != ' ' && (*sv)[pos] != '\t') {
        ++pos;
    }
    const std::string_view token = sv->substr(0, pos);
    sv->remove_prefix(pos);
    return token;
}

bool parse_map_line(std::string_view line, MapEntry *entry) {
    if (entry == nullptr) return false;
    while (!line.empty() && (line.back() == '\n' || line.back() == '\r')) {
        line.remove_suffix(1);
    }
    const std::string_view range_tok = consume_token(&line);
    const size_t dash = range_tok.find('-');
    if (dash == std::string_view::npos) return false;

    uint64_t start = 0;
    uint64_t end = 0;
    if (!parse_hex_u64(range_tok.substr(0, dash), &start) ||
        !parse_hex_u64(range_tok.substr(dash + 1), &end)) {
        return false;
    }

    const std::string_view perms_tok = consume_token(&line);
    if (perms_tok.empty()) return false;

    const std::string_view offset_tok = consume_token(&line);
    uint64_t offset = 0;
    if (!parse_hex_u64(offset_tok, &offset)) return false;

    if (consume_token(&line).empty() || consume_token(&line).empty()) {
        return false;
    }

    while (!line.empty() && (line.front() == ' ' || line.front() == '\t')) {
        line.remove_prefix(1);
    }

    entry->start = static_cast<uintptr_t>(start);
    entry->end = static_cast<uintptr_t>(end);
    entry->offset = offset;
    entry->perms.assign(perms_tok);
    entry->path.assign(line);
    return true;
}

// True when [address, address + length) lies inside one readable mapping
// (and executable when need_exec is set).
bool range_mapped(uintptr_t address, size_t length, bool need_exec) {
    if (length == 0) return false;
    std::ifstream file("/proc/self/maps");
    if (!file.is_open()) return false;
    std::string line;
    MapEntry entry;
    while (std::getline(file, line)) {
        if (!parse_map_line(line, &entry)) continue;
        if (address < entry.start || address >= entry.end || length > entry.end - address) {
            continue;
        }
        if (entry.perms.empty() || entry.perms[0] != 'r') continue;
        if (need_exec && (entry.perms.size() < 3 || entry.perms[2] != 'x')) continue;
        return true;
    }
    return false;
}

struct LibAppSearch {
    uintptr_t base = 0;
    std::string path;
};

int find_libapp_callback(struct dl_phdr_info *info, size_t /*size*/, void *data) {
    if (info->dlpi_name == nullptr || info->dlpi_name[0] == '\0') return 0;
    const std::string_view name(info->dlpi_name);
    const size_t slash = name.rfind('/');
    const std::string_view leaf = (slash != std::string_view::npos) ? name.substr(slash + 1) : name;
    if (leaf != "libapp.so") return 0;
    auto *search = static_cast<LibAppSearch *>(data);
    search->base = static_cast<uintptr_t>(info->dlpi_addr);
    search->path.assign(name);
    return 1;
}

uint16_t read_u16_le(const uint8_t *ptr) {
    return static_cast<uint16_t>(ptr[0]) |
           static_cast<uint16_t>(static_cast<uint16_t>(ptr[1]) << 8);
}

uint32_t read_u32_le(uintptr_t address) {
    const auto *ptr = reinterpret_cast<const volatile uint8_t *>(address);
    return static_cast<uint32_t>(ptr[0]) |
           (static_cast<uint32_t>(ptr[1]) << 8) |
           (static_cast<uint32_t>(ptr[2]) << 16) |
           (static_cast<uint32_t>(ptr[3]) << 24);
}

bool verify_elf_header(uintptr_t base) {
    if (!range_mapped(base, 0x40, false)) return false;
    const auto *header = reinterpret_cast<const uint8_t *>(base);
    if (header[0] != 0x7f || header[1] != 'E' || header[2] != 'L' || header[3] != 'F') {
        return false;
    }
    return read_u16_le(header + 0x12) == 183;  // EM_AARCH64
}

// Resolve the libapp.so base address. HYOS maps the stored ZIP entry in place,
// so the image base is derived from the mapping that covers the entry offset.
uintptr_t find_libapp_base(void) {
    // Layer 1: a regular linker-loaded libapp.so (extracted or older packaging).
    LibAppSearch search;
    dl_iterate_phdr(find_libapp_callback, &search);
    if (search.base != 0 && verify_elf_header(search.base)) return search.base;

    // Layer 2: stored ZIP entry mapped straight from the launcher APK.
    std::ifstream file("/proc/self/maps");
    if (!file.is_open()) return 0;
    std::string line;
    MapEntry entry;
    uintptr_t base = 0;
    while (std::getline(file, line)) {
        if (!parse_map_line(line, &entry)) continue;
        if (entry.path.find("base.apk") == std::string::npos) continue;
        if (entry.offset < home_slideup::kLibAppEntryOffset ||
            entry.offset >= home_slideup::kLibAppEntryOffset + home_slideup::kLibAppEntrySize) {
            continue;
        }
        const uintptr_t candidate =
            entry.start - static_cast<uintptr_t>(entry.offset - home_slideup::kLibAppEntryOffset);
        if (base == 0 || candidate < base) base = candidate;
    }
    if (base == 0) return 0;
    return verify_elf_header(base) ? base : 0;
}

bool apply_site(uintptr_t base, const PatchSite &site) {
    const uintptr_t address = base + static_cast<uintptr_t>(site.offset);
    if ((address & 3u) != 0) {
        LOGE("site %s: unaligned address 0x%llx", site.name,
             static_cast<unsigned long long>(site.offset));
        return false;
    }
    const long page_size = sysconf(_SC_PAGESIZE);
    if (page_size <= 0) return false;
    const uintptr_t page = address & ~static_cast<uintptr_t>(page_size - 1);
    if (!range_mapped(address, sizeof(uint32_t), true)) {
        LOGE("site %s: target page is not mapped executable", site.name);
        return false;
    }
    const uint32_t current = read_u32_le(address);
    if (current != site.expected) {
        LOGE("site %s rejected: at 0x%llx expected 0x18%08x got 0x%08x",
             site.name, static_cast<unsigned long long>(site.offset),
             site.expected, current);
        return false;
    }
    if (mprotect(reinterpret_cast<void *>(page), static_cast<size_t>(page_size),
                 PROT_READ | PROT_WRITE | PROT_EXEC) != 0) {
        LOGE("site %s: mprotect(rwx) failed: %s", site.name, std::strerror(errno));
        return false;
    }
    *reinterpret_cast<volatile uint32_t *>(address) = site.replacement;
    __builtin___clear_cache(reinterpret_cast<char *>(address),
                            reinterpret_cast<char *>(address + sizeof(uint32_t)));
    if (mprotect(reinterpret_cast<void *>(page), static_cast<size_t>(page_size),
                 PROT_READ | PROT_EXEC) != 0) {
        LOGE("site %s: mprotect(rx) restore failed: %s", site.name, std::strerror(errno));
    }
    const uint32_t written = read_u32_le(address);
    if (written != site.replacement) {
        LOGE("site %s: write verification failed: got 0x%08x", site.name, written);
        return false;
    }
    LOGI("site %s patched at 0x%llx: 0x%08x -> 0x%08x",
         site.name, static_cast<unsigned long long>(site.offset),
         site.expected, site.replacement);
    return true;
}

}  // namespace

namespace home_slideup {

static bool g_installed = false;
static bool g_enabled = false;

void set_enabled(bool enabled) {
    g_enabled = enabled;
}

bool enabled() { return g_enabled; }

bool apply(uintptr_t base, int (*hook)(void *, void *, void **), int *patched, int *failed) {
    if (patched != nullptr) *patched = 0;
    if (failed != nullptr) *failed = 0;
    if (base == 0) return false;

    // Verify every site before touching any of them: a libapp.so from another
    // build must leave the launcher stock instead of receiving half a patch.
    for (size_t i = 0; i < kSiteCount; ++i) {
        const uint32_t current = read_u32_le(base + static_cast<uintptr_t>(kSites[i].offset));
        if (current != kSites[i].expected) {
            LOGE("abort: site %s at 0x%llx expected 0x%08x got 0x%08x",
                 kSites[i].name, static_cast<unsigned long long>(kSites[i].offset),
                 kSites[i].expected, current);
            return false;
        }
    }
    int ok = 0;
    int bad = 0;
    for (size_t i = 0; i < kSiteCount; ++i) {
        if (apply_site(base, kSites[i])) {
            ++ok;
        } else {
            ++bad;
        }
    }
    if (patched != nullptr) *patched = ok;
    if (failed != nullptr) *failed = bad;
    if (bad != 0) {
        LOGE("patch incomplete: patched=%d failed=%d; hook skipped", ok, bad);
        return false;
    }

    hc_slideup_trigger_closure =
        reinterpret_cast<void *>(base + static_cast<uintptr_t>(kOpenBySlideUpClosureOffset));
    if (hook == nullptr) {
        LOGE("hook api unavailable; gestures remain stock");
        return false;
    }
    const int rc = hook(
        reinterpret_cast<void *>(base + static_cast<uintptr_t>(kTouchEventOffset)),
        reinterpret_cast<void *>(&hc_slideup_touch_entry),
        &hc_slideup_touch_original);
    if (rc != 0 || hc_slideup_touch_original == nullptr) {
        LOGE("hook_func failed: rc=%d original=%p", rc, hc_slideup_touch_original);
        return false;
    }
    LOGI("hook installed: onTouchEvent=0x%llx original=%p closure=%p",
         static_cast<unsigned long long>(kTouchEventOffset),
         hc_slideup_touch_original, hc_slideup_trigger_closure);
    return true;
}

bool install_now(int (*hook)(void *, void *, void **)) {
    if (!g_enabled) return false;
    char process[128];
    read_cmdline(process, sizeof(process));
    if (!is_launcher_process(process)) return false;
    const uintptr_t candidate = find_libapp_base();
    if (candidate == 0) return false;
    for (size_t index = 0; index < kSiteCount; ++index) {
        if (!range_mapped(candidate + static_cast<uintptr_t>(kSites[index].offset),
                          sizeof(uint32_t), true)) {
            return false;
        }
    }
    if (g_installed) return true;
    g_installed = true;
    return apply(candidate, hook, nullptr, nullptr);
}

bool install(int (*hook)(void *, void *, void **)) {
    if (!g_enabled) return false;
    char process[128];
    read_cmdline(process, sizeof(process));
    if (!is_launcher_process(process)) {
        LOGI("install skipped: process=%s pid=%d", process, getpid());
        return false;
    }

    uintptr_t base = 0;
    const struct timespec poll_delay = {0, 50L * 1000L * 1000L};
    for (int attempt = 0; attempt < 1200 && base == 0; ++attempt) {
        const uintptr_t candidate = find_libapp_base();
        if (candidate != 0) {
            bool ready = true;
            for (size_t index = 0; index < kSiteCount; ++index) {
                if (!range_mapped(candidate + static_cast<uintptr_t>(kSites[index].offset),
                                  sizeof(uint32_t), true)) {
                    ready = false;
                    break;
                }
            }
            if (ready) base = candidate;
        }
        if (base == 0) nanosleep(&poll_delay, nullptr);
    }
    if (base == 0) {
        LOGE("libapp.so not mapped within timeout; giving up");
        return false;
    }
    LOGI("libapp.so base=0x%llx", static_cast<unsigned long long>(base));
    if (g_installed) return true;
    g_installed = true;
    return apply(base, hook, nullptr, nullptr);
}

}  // namespace home_slideup
