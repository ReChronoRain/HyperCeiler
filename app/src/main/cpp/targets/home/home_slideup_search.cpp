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
#include <dlfcn.h>
#include <errno.h>
#include <link.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/system_properties.h>
#include <unistd.h>

#define LOG_TAG "HyperCeiler.SlideUpSearch"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)


namespace {

typedef int (*HookFunction)(void *, void *, void **);
typedef void (*UnhookFunction)(void *);

struct NativeApiEntries {
    uint32_t version;
    HookFunction hook_func;
    UnhookFunction unhook_func;
};

const char kLauncherProcess[] = "com.miui.home";
const uint32_t kNop = 0xD503201Fu;

// File offset and size of the stored `lib/arm64-v8a/libapp.so` ZIP entry in the
// RELEASE-8.01.03.1036 APK (sha256 9d136bc6...9e754). HYOS maps the entry
// in place, so the mapping's file offset identifies the image.
const uint64_t kLibAppEntryOffset = 0x18d8000ULL;
const uint64_t kLibAppEntrySize = 0x1fcce38ULL;

// RELEASE-8.01.03.1036-261123-12141725-R (versionCode 801031036), arm64-v8a.
// Offsets are virtual addresses inside libapp.so. Every site is checked
// against `expected` before writing and refuses the whole build on mismatch.
struct PatchSite {
    const char *name;
    uint64_t offset;
    uint32_t expected;
    uint32_t replacement;
};

const PatchSite kSites[] = {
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

const int kSiteCount = (int)(sizeof(kSites) / sizeof(kSites[0]));

// Release trigger. The overlay-drag machinery in the Rust runtime only opens an
// overlay that is backed by a connected overlay service; on the CN build the
// swipe-up overlay closes again on release. Instead of relying on that
// handshake, hook InternationalContentCenterSwipeController.onTouchEvent (only
// this controller implements it) and, when the event is a pointer-up, invoke
// the launcher's slide-up entry closure directly. The closure resolves the
// search activity and starts it through the launcher's own OpenSearchUtil path.
const uint64_t kTouchEventOffset = 0x1117144ULL;
const uint64_t kOpenBySlideUpClosureOffset = 0x166daa0ULL;


}  // namespace

extern "C" {

// All trampoline state is hidden from the module's exported symbol table and
// uses a feature-specific prefix so it cannot collide with other targets.
__attribute__((visibility("hidden"))) void *hc_slideup_touch_original = NULL;
__attribute__((visibility("hidden"))) void *hc_slideup_trigger_closure = NULL;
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
    out[0] = '\0';
    FILE *file = fopen("/proc/self/cmdline", "rb");
    if (file == NULL) return;
    size_t size = fread(out, 1, cap - 1, file);
    fclose(file);
    out[size] = '\0';
}

int is_launcher_process(const char *name) {
    if (name == NULL || name[0] == '\0') return 0;
    size_t length = strlen(kLauncherProcess);
    if (strcmp(name, kLauncherProcess) == 0) return 1;
    return strncmp(name, kLauncherProcess, length) == 0 && name[length] == ':';
}


struct MapEntry {
    uintptr_t start;
    uintptr_t end;
    uint64_t offset;
    char perms[8];
    char path[256];
};

int parse_map_line(const char *line, MapEntry *entry) {
    unsigned long long start = 0, end = 0, offset = 0;
    char perms[8] = {0};
    int consumed = 0;
    if (sscanf(line, "%llx-%llx %7s %llx %*s %*s %n", &start, &end, perms, &offset,
               &consumed) < 4) {
        return 0;
    }
    if (consumed <= 0) return 0;
    entry->start = (uintptr_t)start;
    entry->end = (uintptr_t)end;
    entry->offset = (uint64_t)offset;
    snprintf(entry->perms, sizeof(entry->perms), "%s", perms);
    const char *path = line + consumed;
    while (*path == ' ' || *path == '\t') ++path;
    snprintf(entry->path, sizeof(entry->path), "%s", path);
    size_t length = strlen(entry->path);
    while (length > 0 && (entry->path[length - 1] == '\n' || entry->path[length - 1] == '\r')) {
        entry->path[--length] = '\0';
    }
    return 1;
}

// True when [address, address + length) lies inside one readable mapping
// (and executable when need_exec is set).
int range_mapped(uintptr_t address, size_t length, int need_exec) {
    if (length == 0) return 0;
    FILE *file = fopen("/proc/self/maps", "r");
    if (file == NULL) return 0;
    char line[512];
    int found = 0;
    while (fgets(line, sizeof(line), file) != NULL) {
        MapEntry entry;
        if (!parse_map_line(line, &entry)) continue;
        if (address < entry.start || address + length > entry.end) continue;
        if (entry.perms[0] != 'r') continue;
        if (need_exec && entry.perms[2] != 'x') continue;
        found = 1;
        break;
    }
    fclose(file);
    return found;
}

struct LibAppSearch {
    uintptr_t base;
    char path[256];
};

int find_libapp_callback(struct dl_phdr_info *info, size_t size, void *data) {
    (void)size;
    const char *name = info->dlpi_name;
    if (name == NULL || name[0] == '\0') return 0;
    const char *leaf = strrchr(name, '/');
    leaf = leaf != NULL ? leaf + 1 : name;
    if (strcmp(leaf, "libapp.so") != 0) return 0;
    LibAppSearch *search = (LibAppSearch *)data;
    search->base = (uintptr_t)info->dlpi_addr;
    snprintf(search->path, sizeof(search->path), "%s", name);
    return 1;
}

int verify_elf_header(uintptr_t base) {
    if (!range_mapped(base, 0x40, 0)) return 0;
    const unsigned char *header = (const unsigned char *)base;
    if (header[0] != 0x7f || header[1] != 'E' || header[2] != 'L' || header[3] != 'F') return 0;
    uint16_t machine = 0;
    memcpy(&machine, header + 0x12, sizeof(machine));
    return machine == 183;  // EM_AARCH64
}

// Resolve the libapp.so base address. HYOS maps the stored ZIP entry in place,
// so the image base is derived from the mapping that covers the entry offset.
uintptr_t find_libapp_base(void) {
    // Layer 1: a regular linker-loaded libapp.so (extracted or older packaging).
    LibAppSearch search;
    memset(&search, 0, sizeof(search));
    dl_iterate_phdr(find_libapp_callback, &search);
    if (search.base != 0 && verify_elf_header(search.base)) return search.base;

    // Layer 2: stored ZIP entry mapped straight from the launcher APK.
    FILE *file = fopen("/proc/self/maps", "r");
    if (file == NULL) return 0;
    char line[512];
    uintptr_t base = 0;
    while (fgets(line, sizeof(line), file) != NULL) {
        MapEntry entry;
        if (!parse_map_line(line, &entry)) continue;
        if (strstr(entry.path, "base.apk") == NULL) continue;
        if (entry.offset < kLibAppEntryOffset ||
            entry.offset >= kLibAppEntryOffset + kLibAppEntrySize) {
            continue;
        }
        uintptr_t candidate = entry.start - (uintptr_t)(entry.offset - kLibAppEntryOffset);
        if (base == 0 || candidate < base) base = candidate;
    }
    fclose(file);
    if (base == 0) return 0;
    return verify_elf_header(base) ? base : 0;
}

int apply_site(uintptr_t base, const PatchSite *site) {
    uintptr_t address = base + (uintptr_t)site->offset;
    long page_size = sysconf(_SC_PAGESIZE);
    if (page_size <= 0) return 0;
    uintptr_t page = address & ~(uintptr_t)(page_size - 1);
    if (!range_mapped(address, sizeof(uint32_t), 1)) {
        LOGE("site %s: target page is not mapped executable", site->name);
        return 0;
    }
    uint32_t current = 0;
    memcpy(&current, (const void *)address, sizeof(current));
    if (current != site->expected) {
        LOGE("site %s rejected: at 0x%llx expected 0x18%08x got 0x%08x",
             site->name, (unsigned long long)site->offset,
             site->expected, current);
        return 0;
    }
    if (mprotect((void *)page, (size_t)page_size, PROT_READ | PROT_WRITE | PROT_EXEC) != 0) {
        LOGE("site %s: mprotect(rwx) failed: %s", site->name, strerror(errno));
        return 0;
    }
    uint32_t replacement = site->replacement;
    memcpy((void *)address, &replacement, sizeof(replacement));
    __builtin___clear_cache((char *)address, (char *)address + sizeof(replacement));
    if (mprotect((void *)page, (size_t)page_size, PROT_READ | PROT_EXEC) != 0) {
        LOGE("site %s: mprotect(rx) restore failed: %s", site->name, strerror(errno));
    }
    uint32_t written = 0;
    memcpy(&written, (const void *)address, sizeof(written));
    if (written != site->replacement) {
        LOGE("site %s: write verification failed: got 0x%08x", site->name, written);
        return 0;
    }
    LOGI("site %s patched at 0x%llx: 0x%08x -> 0x%08x",
         site->name, (unsigned long long)site->offset,
         site->expected, site->replacement);
    return 1;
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
    for (int i = 0; i < kSiteCount; ++i) {
        uint32_t current = 0;
        memcpy(&current, (const void *)(base + (uintptr_t)kSites[i].offset), sizeof(current));
        if (current != kSites[i].expected) {
            LOGE("abort: site %s at 0x%llx expected 0x%08x got 0x%08x",
                 kSites[i].name, (unsigned long long)kSites[i].offset,
                 kSites[i].expected, current);
            return false;
        }
    }
    int ok = 0;
    int bad = 0;
    for (int i = 0; i < kSiteCount; ++i) {
        if (apply_site(base, &kSites[i])) {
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

    hc_slideup_trigger_closure = (void *)(base + (uintptr_t)kOpenBySlideUpClosureOffset);
    if (hook == nullptr) {
        LOGE("hook api unavailable; gestures remain stock");
        return false;
    }
    int rc = hook((void *)(base + (uintptr_t)kTouchEventOffset),
                  (void *)&hc_slideup_touch_entry, &hc_slideup_touch_original);
    if (rc != 0 || hc_slideup_touch_original == nullptr) {
        LOGE("hook_func failed: rc=%d original=%p", rc, hc_slideup_touch_original);
        return false;
    }
    LOGI("hook installed: onTouchEvent=0x%llx original=%p closure=%p",
         (unsigned long long)kTouchEventOffset, hc_slideup_touch_original, hc_slideup_trigger_closure);
    return true;
}

bool install_now(int (*hook)(void *, void *, void **)) {
    if (!g_enabled) return false;
    char process[128];
    read_cmdline(process, sizeof(process));
    if (!is_launcher_process(process)) return false;
    uintptr_t candidate = find_libapp_base();
    if (candidate == 0) return false;
    for (int index = 0; index < kSiteCount; ++index) {
        if (!range_mapped(candidate + (uintptr_t)kSites[index].offset,
                          sizeof(uint32_t), 1)) {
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
    for (int attempt = 0; attempt < 1200 && base == 0; ++attempt) {
        uintptr_t candidate = find_libapp_base();
        if (candidate != 0) {
            int ready = 1;
            for (int index = 0; index < kSiteCount; ++index) {
                if (!range_mapped(candidate + (uintptr_t)kSites[index].offset,
                                  sizeof(uint32_t), 1)) {
                    ready = 0;
                    break;
                }
            }
            if (ready) base = candidate;
        }
        if (base == 0) usleep(50 * 1000);
    }
    if (base == 0) {
        LOGE("libapp.so not mapped within timeout; giving up");
        return false;
    }
    LOGI("libapp.so base=0x%llx", (unsigned long long)base);
    if (g_installed) return true;
    g_installed = true;
    return apply(base, hook, nullptr, nullptr);
}

}  // namespace home_slideup
