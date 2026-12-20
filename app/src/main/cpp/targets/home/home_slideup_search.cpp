/* SPDX-License-Identifier: AGPL-3.0-or-later */
// Version-resilient slide-up global search for the HyperOS 4 launcher
// (com.miui.home 8.01, Dart AOT libapp.so, arm64-v8a).
//
// Locates libapp.so via the shared mapped-APK image discovery helper, parses
// its embedded .gnu_debugdata symbol table (XZ via targets/home/tweaks/xz),
// derives the static region-gate field offset, the five gate branch sites, the
// anonymous slide-up entry closure, the PointerUpEvent class ID pair, and the
// _isDragging field offset directly from the loaded machine code.
// Fails closed if any symbol, invariant, or mapping check fails.

#include "home_slideup_search.h"

#include "targets/home/tweaks/image.h"

extern "C" {
#include "targets/home/tweaks/xz/xz.h"
}

#include <android/log.h>
#include <atomic>
#include <cerrno>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <elf.h>
#include <string>
#include <string_view>
#include <sys/mman.h>
#include <thread>
#include <time.h>
#include <unistd.h>
#include <vector>

#define SLIDEUP_LOG_TAG "HyperCeiler.SlideUpSearch"
#define SLIDEUP_LOGI(...) __android_log_print(ANDROID_LOG_INFO, SLIDEUP_LOG_TAG, __VA_ARGS__)
#define SLIDEUP_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, SLIDEUP_LOG_TAG, __VA_ARGS__)

namespace {

constexpr char kLauncherProcess[] = "com.miui.home";
constexpr uint32_t kNop = 0xD503201Fu;
constexpr uint32_t kMaxSections = 256u;
constexpr uint64_t kMaxCompressedDebugData = 64u << 20;
constexpr size_t kMaxDecompressedDebugData = 32u << 20;
constexpr uint32_t kXzDictMax = 64u << 20;

constexpr const char *kSymInitController =
    "OverlayGetxController.initInternationalCenterController";
constexpr const char *kSymCanShowEffect =
    "InternationalContentCenterSwipeController._canShowEffect";
constexpr const char *kSymBuildContent =
    "_LauncherOverlayWidgetState._buildContent";
constexpr const char *kSymOpenBySlideUp =
    "InternationalContentCenter.openBySlideUp";
constexpr const char *kSymOpenSearchBySlideUp =
    "InternationalContentCenter.openSearchBySlideUp";
constexpr const char *kSymOnTouchEvent =
    "InternationalContentCenterSwipeController.onTouchEvent";

struct SymRange {
    uint64_t va = 0;
    uint64_t size = 0;
    int count = 0;
};

struct ResolvedSymbols {
    SymRange init_controller;
    SymRange can_show_effect;
    SymRange build_content;
    SymRange open_by_slide_up;
    SymRange open_search_by_slide_up;
    SymRange on_touch_event;
    uint64_t build_content_next_va = 0;
};

struct GateSite {
    const char *name = nullptr;
    uint64_t va = 0;
    uint32_t expected = 0;
    uint32_t replacement = 0;
};

struct CidPair {
    uint64_t va = 0;
    uint32_t cid1 = 0;
    uint32_t cid2 = 0;
    bool is_tbnz = false;
    uint64_t branch_target = 0;
};

struct SlideUpPlan {
    uint32_t thr_off = 0;
    uint32_t field_off = 0;
    GateSite gates[5]{};
    uint64_t touch_event_va = 0;
    uint64_t closure_va = 0;
    uint32_t up_cid1 = 0;
    uint32_t up_cid2 = 0;
    uint32_t dragging_off = 0;
};

}  // namespace

extern "C" {

// Hidden trampoline state (feature-specific prefix avoids symbol collisions).
__attribute__((visibility("hidden"))) void *hc_slideup_touch_original = nullptr;
__attribute__((visibility("hidden"))) void *hc_slideup_trigger_closure = nullptr;
__attribute__((visibility("hidden"))) uint32_t hc_slideup_enabled = 0;
__attribute__((visibility("hidden"))) uint32_t hc_slideup_up_cid1 = 0;
__attribute__((visibility("hidden"))) uint32_t hc_slideup_up_cid2 = 0;
__attribute__((visibility("hidden"))) uint32_t hc_slideup_dragging_off = 0;
__attribute__((visibility("hidden"))) int hc_slideup_trigger_count = 0;

void hc_slideup_log_trigger(void) {
    const int count = __atomic_add_fetch(&hc_slideup_trigger_count, 1, __ATOMIC_RELAXED);
    SLIDEUP_LOGI("slide-up triggered: closure returned (count=%d)", count);
}

void hc_slideup_touch_entry(void);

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
    "  mov w17, #0\n"
    "  adrp x16, hc_slideup_enabled\n"
    "  ldr w4, [x16, :lo12:hc_slideup_enabled]\n"
    "  cbz w4, 2f\n"
    "  cmp w2, w22\n"
    "  b.eq 2f\n"
    "  tbz w2, #0, 2f\n"
    "  ldur x4, [x2, #-1]\n"
    "  ubfx x4, x4, #12, #20\n"
    "  adrp x16, hc_slideup_up_cid1\n"
    "  ldr w5, [x16, :lo12:hc_slideup_up_cid1]\n"
    "  cmp w4, w5\n"
    "  b.eq 1f\n"
    "  adrp x16, hc_slideup_up_cid2\n"
    "  ldr w5, [x16, :lo12:hc_slideup_up_cid2]\n"
    "  cmp w4, w5\n"
    "  b.ne 2f\n"
    "1:\n"
    "  cmp w1, w22\n"
    "  b.eq 2f\n"
    "  tbz w1, #0, 2f\n"
    "  adrp x16, hc_slideup_dragging_off\n"
    "  ldr w5, [x16, :lo12:hc_slideup_dragging_off]\n"
    "  cbz w5, 2f\n"
    "  ldr w4, [x1, x5]\n"
    "  tbnz w4, #4, 2f\n"
    "  mov w17, #1\n"
    "2:\n"
    "  str x17, [x15, #-16]!\n"
    "  adrp x16, hc_slideup_touch_original\n"
    "  ldr x16, [x16, :lo12:hc_slideup_touch_original]\n"
    "  cbz x16, 3f\n"
    "  blr x16\n"
    "3:\n"
    "  ldr x17, [x15], #16\n"
    "  stp x0, x1, [x15, #-16]!\n"
    "  cbz w17, 4f\n"
    "  adrp x16, hc_slideup_trigger_closure\n"
    "  ldr x16, [x16, :lo12:hc_slideup_trigger_closure]\n"
    "  cbz x16, 4f\n"
    "  blr x16\n"
    "  str x15, [sp, #-16]!\n"
    "  bl hc_slideup_log_trigger\n"
    "  ldr x15, [sp], #16\n"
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

std::atomic_bool g_enabled{false};
std::atomic_bool g_worker_started{false};
std::atomic_bool g_installed{false};

bool is_launcher_process() {
    char name[128]{};
    FILE *file = std::fopen("/proc/self/cmdline", "r");
    if (file == nullptr) return false;
    const size_t got = std::fread(name, 1, sizeof(name) - 1, file);
    std::fclose(file);
    if (got == 0) return false;
    const std::string_view proc(name);
    constexpr std::string_view kPrefix(kLauncherProcess);
    if (proc == kPrefix) return true;
    return proc.size() > kPrefix.size() &&
           proc.substr(0, kPrefix.size()) == kPrefix &&
           proc[kPrefix.size()] == ':';
}

bool bytes_in_buffer(uint64_t offset, uint64_t length, size_t total) {
    return offset <= total && length <= static_cast<uint64_t>(total) - offset;
}

const char *str_at(const char *tab, uint64_t size, uint32_t offset) {
    if (offset >= size) return nullptr;
    const void *nul = std::memchr(tab + offset, '\0', static_cast<size_t>(size - offset));
    return nul != nullptr ? (tab + offset) : nullptr;
}

bool valid_elf64_arm64(const Elf64_Ehdr &eh) {
    return std::memcmp(eh.e_ident, ELFMAG, SELFMAG) == 0 &&
           eh.e_ident[EI_CLASS] == ELFCLASS64 &&
           eh.e_ident[EI_DATA] == ELFDATA2LSB &&
           eh.e_ident[EI_VERSION] == EV_CURRENT &&
           eh.e_machine == EM_AARCH64 &&
           eh.e_version == EV_CURRENT &&
           eh.e_shentsize == sizeof(Elf64_Shdr) &&
           eh.e_shnum > 0 &&
           eh.e_shnum <= kMaxSections &&
           eh.e_shstrndx < eh.e_shnum;
}

bool decompress_xz(const std::vector<uint8_t> &packed, std::vector<uint8_t> *out) {
    if (out == nullptr || packed.empty()) return false;
    xz_crc32_init();
    struct xz_dec *dec = xz_dec_init(XZ_DYNALLOC, kXzDictMax);
    if (dec == nullptr) return false;
    out->assign(2u << 20, 0);
    struct xz_buf buf{};
    buf.in = packed.data();
    buf.in_size = packed.size();
    buf.out = out->data();
    buf.out_size = out->size();
    enum xz_ret ret = XZ_OK;
    for (unsigned round = 0; round < 512; ++round) {
        const size_t prev_in = buf.in_pos;
        const size_t prev_out = buf.out_pos;
        ret = xz_dec_run(dec, &buf);
        if (ret == XZ_UNSUPPORTED_CHECK) continue;
        if (ret == XZ_STREAM_END) {
            out->resize(buf.out_pos);
            xz_dec_end(dec);
            return true;
        }
        if (ret != XZ_OK) break;
        if (buf.out_pos == out->size()) {
            if (out->size() >= kMaxDecompressedDebugData) break;
            const size_t next = out->size() * 2u;
            out->resize(next <= kMaxDecompressedDebugData ? next : kMaxDecompressedDebugData);
            buf.out = out->data();
            buf.out_size = out->size();
            continue;
        }
        if (prev_in == buf.in_pos && prev_out == buf.out_pos) break;
    }
    xz_dec_end(dec);
    return false;
}

bool extract_debugdata_elf(const home_layout_engine::Image &image, std::vector<uint8_t> *debug_elf) {
    Elf64_Ehdr eh{};
    if (!home_layout_engine::ReadImageFile(image, 0, &eh, sizeof(eh)) || !valid_elf64_arm64(eh)) {
        return false;
    }
    std::vector<Elf64_Shdr> shdrs(eh.e_shnum);
    if (!home_layout_engine::ReadImageFile(image, eh.e_shoff, shdrs.data(),
                                           shdrs.size() * sizeof(Elf64_Shdr))) {
        return false;
    }
    const Elf64_Shdr &shstr = shdrs[eh.e_shstrndx];
    if (shstr.sh_type != SHT_STRTAB || shstr.sh_size == 0 || shstr.sh_size > (1u << 20)) {
        return false;
    }
    std::vector<char> shstr_buf(static_cast<size_t>(shstr.sh_size), '\0');
    if (!home_layout_engine::ReadImageFile(image, shstr.sh_offset, shstr_buf.data(), shstr_buf.size())) {
        return false;
    }
    const Elf64_Shdr *debug_sec = nullptr;
    for (uint32_t i = 0; i < eh.e_shnum; ++i) {
        const char *name = str_at(shstr_buf.data(), shstr.sh_size, shdrs[i].sh_name);
        if (name != nullptr && std::strcmp(name, ".gnu_debugdata") == 0) {
            debug_sec = &shdrs[i];
            break;
        }
    }
    if (debug_sec == nullptr || debug_sec->sh_size == 0 ||
        debug_sec->sh_size > kMaxCompressedDebugData) {
        return false;
    }
    std::vector<uint8_t> packed(static_cast<size_t>(debug_sec->sh_size));
    if (!home_layout_engine::ReadImageFile(image, debug_sec->sh_offset, packed.data(), packed.size())) {
        return false;
    }
    return decompress_xz(packed, debug_elf);
}

void record_symbol(std::string_view name, uint64_t va, uint64_t size,
                   const char *target, SymRange *slot) {
    if (name != target) return;
    slot->va = va;
    slot->size = size;
    ++slot->count;
}

bool find_sym_sections(const std::vector<uint8_t> &elf, const Elf64_Shdr **symtab,
                       const Elf64_Shdr **strtab,
                       const std::vector<Elf64_Shdr> &shdrs, uint16_t shstrndx) {
    const Elf64_Shdr &shstr = shdrs[shstrndx];
    if (!bytes_in_buffer(shstr.sh_offset, shstr.sh_size, elf.size())) return false;
    const char *shstr_tab = reinterpret_cast<const char *>(elf.data() + shstr.sh_offset);
    for (const auto &sh : shdrs) {
        const char *sec_name = str_at(shstr_tab, shstr.sh_size, sh.sh_name);
        if (sec_name == nullptr) continue;
        if (std::strcmp(sec_name, ".symtab") == 0) *symtab = &sh;
        if (std::strcmp(sec_name, ".strtab") == 0) *strtab = &sh;
    }
    if (*symtab == nullptr || *strtab == nullptr || (*symtab)->sh_entsize < sizeof(Elf64_Sym)) {
        return false;
    }
    return bytes_in_buffer((*symtab)->sh_offset, (*symtab)->sh_size, elf.size()) &&
           bytes_in_buffer((*strtab)->sh_offset, (*strtab)->sh_size, elf.size());
}

uint64_t find_next_symbol_va(const std::vector<uint8_t> &elf, const Elf64_Shdr &symtab,
                             uint64_t after_va) {
    const size_t sym_count = static_cast<size_t>(symtab.sh_size / symtab.sh_entsize);
    uint64_t next_va = UINT64_MAX;
    for (size_t i = 0; i < sym_count; ++i) {
        Elf64_Sym sym{};
        std::memcpy(&sym, elf.data() + symtab.sh_offset + i * symtab.sh_entsize, sizeof(sym));
        if (sym.st_value > after_va && sym.st_value < next_va) next_va = sym.st_value;
    }
    return next_va;
}

bool parse_required_symbols(const std::vector<uint8_t> &elf, ResolvedSymbols *out) {
    if (out == nullptr || elf.size() < sizeof(Elf64_Ehdr)) return false;
    Elf64_Ehdr eh{};
    std::memcpy(&eh, elf.data(), sizeof(eh));
    if (!valid_elf64_arm64(eh) ||
        !bytes_in_buffer(eh.e_shoff, uint64_t(eh.e_shnum) * sizeof(Elf64_Shdr), elf.size())) {
        return false;
    }
    std::vector<Elf64_Shdr> shdrs(eh.e_shnum);
    std::memcpy(shdrs.data(), elf.data() + eh.e_shoff, shdrs.size() * sizeof(Elf64_Shdr));
    const Elf64_Shdr *symtab = nullptr;
    const Elf64_Shdr *strtab = nullptr;
    if (!find_sym_sections(elf, &symtab, &strtab, shdrs, eh.e_shstrndx)) return false;
    const char *str_base = reinterpret_cast<const char *>(elf.data() + strtab->sh_offset);
    const size_t sym_count = static_cast<size_t>(symtab->sh_size / symtab->sh_entsize);
    for (size_t i = 0; i < sym_count; ++i) {
        Elf64_Sym sym{};
        std::memcpy(&sym, elf.data() + symtab->sh_offset + i * symtab->sh_entsize, sizeof(sym));
        if (sym.st_value == 0) continue;
        const char *name = str_at(str_base, strtab->sh_size, sym.st_name);
        if (name == nullptr) continue;
        const std::string_view sv(name);
        record_symbol(sv, sym.st_value, sym.st_size, kSymInitController, &out->init_controller);
        record_symbol(sv, sym.st_value, sym.st_size, kSymCanShowEffect, &out->can_show_effect);
        record_symbol(sv, sym.st_value, sym.st_size, kSymBuildContent, &out->build_content);
        record_symbol(sv, sym.st_value, sym.st_size, kSymOpenBySlideUp, &out->open_by_slide_up);
        record_symbol(sv, sym.st_value, sym.st_size, kSymOpenSearchBySlideUp, &out->open_search_by_slide_up);
        record_symbol(sv, sym.st_value, sym.st_size, kSymOnTouchEvent, &out->on_touch_event);
    }
    const bool unique =
        out->init_controller.count == 1 && out->can_show_effect.count == 1 &&
        out->build_content.count == 1 && out->open_by_slide_up.count == 1 &&
        out->open_search_by_slide_up.count == 1 && out->on_touch_event.count == 1;
    if (!unique) return false;
    const uint64_t next_va = find_next_symbol_va(elf, *symtab, out->build_content.va);
    if (next_va == UINT64_MAX || next_va <= out->build_content.va + out->build_content.size) {
        return false;
    }
    out->build_content_next_va = next_va;
    return true;
}

uint32_t read_u32_le(uintptr_t address) {
    const auto *ptr = reinterpret_cast<const volatile uint8_t *>(address);
    return static_cast<uint32_t>(ptr[0]) |
           (static_cast<uint32_t>(ptr[1]) << 8) |
           (static_cast<uint32_t>(ptr[2]) << 16) |
           (static_cast<uint32_t>(ptr[3]) << 24);
}

bool read_code_word(const home_layout_engine::Image &image, uint64_t va, uint32_t *out) {
    if (out == nullptr || (va & 3u) != 0) return false;
    const uintptr_t addr = image.base + static_cast<uintptr_t>(va);
    if (!home_layout_engine::RangeInImage(image, addr, sizeof(uint32_t))) return false;
    *out = read_u32_le(addr);
    return true;
}

bool range_executable(const home_layout_engine::Image &image, uint64_t va, size_t len) {
    const uintptr_t addr = image.base + static_cast<uintptr_t>(va);
    for (size_t i = 0; i < image.segmentCount; ++i) {
        const auto &seg = image.segments[i];
        if ((seg.flags & PF_X) == 0 || (seg.flags & PF_R) == 0) continue;
        if (addr >= seg.begin && addr < seg.end && len <= seg.end - addr) return true;
    }
    return false;
}

bool is_tbz_tbnz_w0_b4(uint32_t w, bool *is_tbnz, int32_t *imm14) {
    const uint32_t masked = w & 0xFFF8001Fu;
    if (masked != 0x36200000u && masked != 0x37200000u) return false;
    if (is_tbnz != nullptr) *is_tbnz = (w & 0x01000000u) != 0;
    if (imm14 != nullptr) {
        int32_t imm = static_cast<int32_t>((w >> 5) & 0x3FFFu);
        if (imm & 0x2000) imm -= 0x4000;
        *imm14 = imm;
    }
    return true;
}

bool find_unique_gate(const home_layout_engine::Image &image, const SymRange &sym,
                      const char *label, bool filter_slot, uint32_t *thr_off,
                      uint32_t *field_off, GateSite *out) {
    if (sym.size < 16 || !range_executable(image, sym.va, static_cast<size_t>(sym.size))) {
        return false;
    }
    int hits = 0;
    const uint64_t end = sym.va + sym.size;
    for (uint64_t va = sym.va; va + 12 <= end; va += 4) {
        uint32_t w0 = 0, w1 = 0, w2 = 0;
        if (!read_code_word(image, va, &w0) ||
            !read_code_word(image, va + 4, &w1) ||
            !read_code_word(image, va + 8, &w2)) {
            return false;
        }
        // ldr x0, [x26, #thr_off]; ldr x0, [x0, #field_off]; ldr x16, [x27, #imm]
        if ((w0 & 0xFFC003FFu) != 0xF9400340u) continue;
        if ((w1 & 0xFFC003FFu) != 0xF9400000u) continue;
        if ((w2 & 0xFFC003FFu) != 0xF9400370u) continue;
        const uint32_t cand_thr = ((w0 >> 10) & 0xFFFu) * 8u;
        const uint32_t cand_field = ((w1 >> 10) & 0xFFFu) * 8u;
        if (filter_slot && (cand_thr != *thr_off || cand_field != *field_off)) continue;
        for (uint64_t j = 3; j < 12 && va + j * 4 < end; ++j) {
            uint32_t wj = 0;
            if (!read_code_word(image, va + j * 4, &wj)) return false;
            bool is_tbnz = false;
            int32_t imm14 = 0;
            if (!is_tbz_tbnz_w0_b4(wj, &is_tbnz, &imm14)) continue;
            if (imm14 <= 0 || imm14 >= 0x100) continue;
            if (hits == 0) {
                *thr_off = cand_thr;
                *field_off = cand_field;
                out->name = label;
                out->va = va + j * 4;
                out->expected = wj;
                out->replacement = is_tbnz ? kNop : (0x14000000u | static_cast<uint32_t>(imm14));
            }
            ++hits;
            break;
        }
    }
    return hits == 1;
}

bool find_slideup_closure(const home_layout_engine::Image &image,
                          const ResolvedSymbols &syms, uint64_t *closure_va) {
    const uint64_t gap_start = syms.build_content.va + syms.build_content.size;
    const uint64_t gap_end = syms.build_content_next_va;
    if (gap_end <= gap_start || !range_executable(image, gap_start, static_cast<size_t>(gap_end - gap_start))) {
        return false;
    }
    uint64_t current_entry = 0;
    uint64_t found = 0;
    for (uint64_t va = gap_start; va + 4 <= gap_end; va += 4) {
        uint32_t w = 0;
        if (!read_code_word(image, va, &w)) return false;
        if (w == 0xA9BF79FDu) {  // stp x29, x30, [x15, #-16]!
            current_entry = va;
            continue;
        }
        if ((w & 0xFC000000u) == 0x94000000u && current_entry != 0) {
            int32_t imm26 = static_cast<int32_t>(w & 0x03FFFFFFu);
            if (imm26 & 0x02000000) imm26 -= 0x04000000;
            const uint64_t target = static_cast<uint64_t>(static_cast<int64_t>(va) + int64_t(imm26) * 4);
            if (target == syms.open_by_slide_up.va) {
                if (found != 0 && found != current_entry) return false;
                found = current_entry;
            }
        }
    }
    if (found == 0) return false;
    *closure_va = found;
    return true;
}

bool find_pointer_up_contract(const home_layout_engine::Image &image, const SymRange &on_touch,
                              uint32_t *cid1, uint32_t *cid2, uint32_t *dragging_off) {
    if (on_touch.size < 32 || !range_executable(image, on_touch.va, static_cast<size_t>(on_touch.size))) {
        return false;
    }
    std::vector<CidPair> pairs;
    const uint64_t end = on_touch.va + on_touch.size;
    for (uint64_t va = on_touch.va; va + 32 <= end; va += 4) {
        uint32_t w[7]{};
        for (int i = 0; i < 7; ++i) {
            if (!read_code_word(image, va + static_cast<uint64_t>(i) * 4, &w[i])) return false;
        }
        // ubfx x3, x3, #12, #20; (movz x17, #cid; cmp x3, x17; b.eq) x2
        if (w[0] != 0xD34C7C63u) continue;
        if ((w[1] & 0xFFE0001Fu) != 0xD2800011u || w[2] != 0xEB11007Fu || (w[3] & 0xFF00001Fu) != 0x54000000u) continue;
        if ((w[4] & 0xFFE0001Fu) != 0xD2800011u || w[5] != 0xEB11007Fu || (w[6] & 0xFF00001Fu) != 0x54000000u) continue;
        CidPair p{};
        p.va = va;
        p.cid1 = (w[1] >> 5) & 0xFFFFu;
        p.cid2 = (w[4] >> 5) & 0xFFFFu;
        for (uint64_t k = 7; k < 13 && va + k * 4 < end; ++k) {
            uint32_t wk = 0;
            if (!read_code_word(image, va + k * 4, &wk)) return false;
            int32_t imm14 = 0;
            if (is_tbz_tbnz_w0_b4(wk, &p.is_tbnz, &imm14)) {
                p.branch_target = static_cast<uint64_t>(
                    static_cast<int64_t>(va + k * 4) + int64_t(imm14) * 4);
                pairs.push_back(p);
                break;
            }
        }
    }
    // Dart compiles: Move (tbnz), Up (tbz), Cancel (tbnz), Up velocity guard (tbnz).
    if (pairs.size() != 4) return false;
    const bool shape_ok = pairs[0].is_tbnz && !pairs[1].is_tbnz &&
                          pairs[2].is_tbnz && pairs[3].is_tbnz;
    const bool up_pair_matches =
        pairs[1].cid1 == pairs[3].cid1 && pairs[1].cid2 == pairs[3].cid2;
    const bool up_cids_nonzero = pairs[1].cid1 != 0 && pairs[1].cid2 != 0;
    if (!shape_ok || !up_pair_matches || !up_cids_nonzero) return false;

    for (uint64_t k = 0; k < 4; ++k) {
        uint32_t wl = 0, wa = 0;
        if (!read_code_word(image, pairs[1].branch_target + k * 4, &wl) ||
            !read_code_word(image, pairs[1].branch_target + (k + 1) * 4, &wa)) {
            return false;
        }
        // ldur w0, [xN, #simm9]; add x0, x0, x28, lsl #32
        if ((wl & 0xFFE00C1Fu) == 0xB8400000u && wa == 0x8B1C8000u) {
            int32_t simm9 = static_cast<int32_t>((wl >> 12) & 0x1FFu);
            if (simm9 & 0x100) simm9 -= 0x200;
            if (simm9 <= 0 || simm9 >= 0x100) return false;
            *cid1 = pairs[1].cid1;
            *cid2 = pairs[1].cid2;
            *dragging_off = static_cast<uint32_t>(simm9);
            return true;
        }
    }
    return false;
}

bool build_plan(const home_layout_engine::Image &image, SlideUpPlan *plan) {
    std::vector<uint8_t> debug_elf;
    if (!extract_debugdata_elf(image, &debug_elf)) {
        SLIDEUP_LOGE("failed to extract libapp.so .gnu_debugdata");
        return false;
    }
    ResolvedSymbols syms{};
    if (!parse_required_symbols(debug_elf, &syms)) {
        SLIDEUP_LOGE("required slide-up symbols missing or ambiguous");
        return false;
    }
    if (!find_unique_gate(image, syms.init_controller, "initInternationalCenterController",
                          false, &plan->thr_off, &plan->field_off, &plan->gates[0]) ||
        !find_unique_gate(image, syms.can_show_effect, "_canShowEffect",
                          true, &plan->thr_off, &plan->field_off, &plan->gates[1]) ||
        !find_unique_gate(image, syms.build_content, "_buildContent",
                          true, &plan->thr_off, &plan->field_off, &plan->gates[2]) ||
        !find_unique_gate(image, syms.open_by_slide_up, "openBySlideUp",
                          true, &plan->thr_off, &plan->field_off, &plan->gates[3]) ||
        !find_unique_gate(image, syms.open_search_by_slide_up, "openSearchBySlideUp",
                          true, &plan->thr_off, &plan->field_off, &plan->gates[4])) {
        SLIDEUP_LOGE("region-gate signature check failed (thr=%u field=%u)", plan->thr_off, plan->field_off);
        return false;
    }
    if (!find_slideup_closure(image, syms, &plan->closure_va)) {
        SLIDEUP_LOGE("slide-up entry closure not uniquely resolved");
        return false;
    }
    if (!find_pointer_up_contract(image, syms.on_touch_event, &plan->up_cid1,
                                  &plan->up_cid2, &plan->dragging_off)) {
        SLIDEUP_LOGE("onTouchEvent PointerUpEvent/dragging contract mismatch");
        return false;
    }
    plan->touch_event_va = syms.on_touch_event.va;
    return true;
}

bool write_code_word(const home_layout_engine::Image &image, const char *name,
                     uint64_t va, uint32_t value) {
    const uintptr_t addr = image.base + static_cast<uintptr_t>(va);
    const long page_size = sysconf(_SC_PAGESIZE);
    if (page_size <= 0 || (addr & 3u) != 0 || !range_executable(image, va, sizeof(uint32_t))) {
        return false;
    }
    const uintptr_t page = addr & ~static_cast<uintptr_t>(page_size - 1);
    if (mprotect(reinterpret_cast<void *>(page), static_cast<size_t>(page_size),
                 PROT_READ | PROT_WRITE | PROT_EXEC) != 0) {
        SLIDEUP_LOGE("site %s mprotect(rwx) failed: %s", name, std::strerror(errno));
        return false;
    }
    *reinterpret_cast<volatile uint32_t *>(addr) = value;
    __builtin___clear_cache(reinterpret_cast<char *>(addr),
                            reinterpret_cast<char *>(addr + sizeof(uint32_t)));
    if (mprotect(reinterpret_cast<void *>(page), static_cast<size_t>(page_size),
                 PROT_READ | PROT_EXEC) != 0) {
        SLIDEUP_LOGE("site %s mprotect(rx) restore failed: %s", name, std::strerror(errno));
    }
    return read_u32_le(addr) == value;
}

bool apply_site(const home_layout_engine::Image &image, const GateSite &site) {
    const bool ok = write_code_word(image, site.name, site.va, site.replacement);
    if (ok) {
        SLIDEUP_LOGI("site %s patched at 0x%llx: 0x%08x -> 0x%08x", site.name,
             static_cast<unsigned long long>(site.va), site.expected, site.replacement);
    }
    return ok;
}

void rollback_sites(const home_layout_engine::Image &image, const SlideUpPlan &plan,
                    size_t count) {
    for (size_t i = 0; i < count; ++i) {
        const auto &site = plan.gates[i];
        (void)write_code_word(image, site.name, site.va, site.expected);
    }
}

bool locate_libapp(home_layout_engine::Image *out) {
    if (home_layout_engine::FindImageFromMappedApks("libapp.so", out)) return true;
    return home_layout_engine::FindImageByName("libapp.so", out);
}

bool apply_plan(const home_layout_engine::Image &image, const SlideUpPlan &plan,
                int (*hook)(void *, void *, void **)) {
    if (hook == nullptr) return false;
    // Verify all sites are executable and unchanged before patching any page.
    for (const auto &site : plan.gates) {
        uint32_t current = 0;
        if (!range_executable(image, site.va, sizeof(uint32_t)) ||
            !read_code_word(image, site.va, &current) || current != site.expected) {
            SLIDEUP_LOGE("abort: site %s drifted at 0x%llx", site.name,
                 static_cast<unsigned long long>(site.va));
            return false;
        }
    }
    size_t applied = 0;
    for (const auto &site : plan.gates) {
        if (!apply_site(image, site)) {
            rollback_sites(image, plan, applied);
            return false;
        }
        ++applied;
    }
    hc_slideup_up_cid1 = plan.up_cid1;
    hc_slideup_up_cid2 = plan.up_cid2;
    hc_slideup_dragging_off = plan.dragging_off;
    hc_slideup_trigger_closure = reinterpret_cast<void *>(image.base + static_cast<uintptr_t>(plan.closure_va));
    // hc_slideup_enabled is owned exclusively by set_enabled() via atomic store.

    const int rc = hook(
        reinterpret_cast<void *>(image.base + static_cast<uintptr_t>(plan.touch_event_va)),
        reinterpret_cast<void *>(&hc_slideup_touch_entry),
        &hc_slideup_touch_original);
    if (rc != 0 || hc_slideup_touch_original == nullptr) {
        __atomic_store_n(&hc_slideup_enabled, 0u, __ATOMIC_RELEASE);
        rollback_sites(image, plan, applied);
        SLIDEUP_LOGE("hook_func failed: rc=%d original=%p", rc, hc_slideup_touch_original);
        return false;
    }
    SLIDEUP_LOGI("installed: onTouchEvent=0x%llx closure=0x%llx cid=(0x%x,0x%x) dragOff=%u thr=%u field=%u",
         static_cast<unsigned long long>(plan.touch_event_va),
         static_cast<unsigned long long>(plan.closure_va),
         plan.up_cid1, plan.up_cid2, plan.dragging_off, plan.thr_off, plan.field_off);
    return true;
}

void run_install_worker(int (*hook)(void *, void *, void **), bool wait_for_mapping) {
    if (!g_enabled.load(std::memory_order_acquire) || !is_launcher_process()) return;
    home_layout_engine::Image image{};
    bool found = false;
    const struct timespec delay = {0, 50L * 1000L * 1000L};
    const int max_attempts = wait_for_mapping ? 600 : 1;
    for (int i = 0; i < max_attempts && !found; ++i) {
        found = locate_libapp(&image);
        if (!found && wait_for_mapping) nanosleep(&delay, nullptr);
    }
    if (!found) {
        SLIDEUP_LOGE("libapp.so mapping unavailable");
        g_worker_started.store(false, std::memory_order_release);
        return;
    }
    SlideUpPlan plan{};
    if (!build_plan(image, &plan)) {
        g_installed.store(true, std::memory_order_release);  // fail-closed once per process
        return;
    }
    if (!g_enabled.load(std::memory_order_acquire)) {
        g_worker_started.store(false, std::memory_order_release);
        return;
    }
    if (g_installed.exchange(true, std::memory_order_acq_rel)) return;
    (void)apply_plan(image, plan, hook);
}

void launch_worker(int (*hook)(void *, void *, void **), bool wait_for_mapping) {
    if (hook == nullptr || !g_enabled.load(std::memory_order_acquire) ||
        g_installed.load(std::memory_order_acquire) || !is_launcher_process()) {
        return;
    }
    if (g_worker_started.exchange(true, std::memory_order_acq_rel)) return;
    std::thread([hook, wait_for_mapping]() {
        run_install_worker(hook, wait_for_mapping);
    }).detach();
}

}  // namespace

namespace home_slideup {

void set_enabled(bool enabled) {
    g_enabled.store(enabled, std::memory_order_release);
    __atomic_store_n(&hc_slideup_enabled, enabled ? 1u : 0u, __ATOMIC_RELEASE);
}

bool enabled() {
    return g_enabled.load(std::memory_order_acquire);
}

void install(int (*hook)(void *, void *, void **)) {
    launch_worker(hook, true);
}

void install_now(int (*hook)(void *, void *, void **)) {
    launch_worker(hook, false);
}

}  // namespace home_slideup
