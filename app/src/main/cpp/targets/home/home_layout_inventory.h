/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once
#include "home_first_render_cost.h"
#include "nativehook/native_image.h"
#include <array>
#include <cstring>
#include <fstream>
#include <istream>
#include <memory>
#include <new>

namespace home_layout {
inline constexpr size_t kLayoutInventoryBlockBytes=8192;

// Optional cold-start diagnostics. The stream time is part of inventory,
// not an independent phase. Keep ownership lookup outside the parser.
struct InventoryCost {
    first_render::Cost inventory, stream, ownership;
};

// Each stable read still takes two independent, complete inventories. A line
// that could belong to either container must end with its exact path (optionally
// followed by the kernel deletion marker). Keep every possible row, including
// writable/duplicate/sibling mappings. Only the normal NHK parser and image
// windows decide ownership. No state is reused across reads.
inline std::vector<nhk::FileMapping> layout_inventory(std::istream& maps,
    std::string_view native_path, std::string_view dart_path, InventoryCost* cost=nullptr) {
    first_render::Measure elapsed(cost ? &cost->inventory : nullptr);
    std::vector<nhk::FileMapping> candidates;
    std::string selected, partial;
    size_t lines=0, bytes=0;
    const auto consume=[&](std::string_view line, bool joined) {
        if (++lines>nhk::kMaxFileInventoryLines) return false;
        const auto normalized=nhk::strip_deleted(line);
        if ((!native_path.empty() && normalized.ends_with(native_path))
            || (!dart_path.empty() && normalized.ends_with(dart_path))) {
            // Most lines can be discarded without copying. Only the split
            // rows already have their own trailing NUL in partial.
            if (!joined) selected.assign(line);
            nhk::append_file_mapping(candidates, joined ? partial : selected);
        }
        return true;
    };
    // A debug libc++ getline may invoke several out-of-line functions per
    // character. Read whole blocks and only copy a row if it crosses a block
    // boundary or could belong to one of the two containers.
    std::array<char,kLayoutInventoryBlockBytes> block;
    for (;;) {
        {
            first_render::Measure reading(cost ? &cost->stream : nullptr);
            maps.read(block.data(),block.size());
        }
        const auto n=maps.gcount();
        if (maps.bad() || (maps.fail()&&!maps.eof()) || n<0 || size_t(n)>block.size()
            || size_t(n)>nhk::kMaxFileInventoryBytes-bytes) return {};
        bytes+=size_t(n);
        const char* p=block.data();
        const char* end=p+n;
        while (p<end) {
            const auto* nl=static_cast<const char*>(std::memchr(p,'\n',size_t(end-p)));
            if (!nl) {
                partial.append(p,size_t(end-p));
                break;
            }
            if (partial.empty()) {
                if (!consume({p,size_t(nl-p)}, false)) return {};
            } else {
                partial.append(p,size_t(nl-p));
                if (!consume(partial, true)) return {};
                partial.clear();
            }
            p=nl+1;
        }
        if (maps.eof()) break;
        if (!n) return {};
    }
    // As in parse_file_mappings, charge a virtual newline even for an
    // unterminated final row. Never return an earlier valid prefix on overflow.
    if (!partial.empty() && (bytes>=nhk::kMaxFileInventoryBytes || !consume(partial, true))) return {};
    return candidates;
}

// libc++ normally refills its filebuf in 4 KiB chunks. A larger, per-open
// buffer can reduce underflow/fread calls without changing the parser's
// block size, accounting or independent snapshots. The local stream is
// destroyed before its buffer parameter. Allocation failure leaves the
// stream's normal buffering in place.
using LayoutInventoryBuffer=std::array<char,32*1024>;
inline std::vector<nhk::FileMapping> read_layout_inventory_file(
    const char* path, std::string_view native_path, std::string_view dart_path,
    InventoryCost* cost=nullptr, std::unique_ptr<LayoutInventoryBuffer> buffer=
        std::unique_ptr<LayoutInventoryBuffer>(new(std::nothrow) LayoutInventoryBuffer)) {
    std::ifstream maps;
    if(buffer)maps.rdbuf()->pubsetbuf(buffer->data(),static_cast<std::streamsize>(buffer->size()));
    maps.open(path);
    if(!maps)return {};
    return layout_inventory(maps,native_path,dart_path,cost);
}

// The caller does not know which APK contains the launcher yet. Keep all
// candidates in file order, including deleted, duplicate and writable rows.
// Only FindImageFromMappedApks and the subsequent cross-check choose a source.
inline std::vector<nhk::FileMapping> launcher_apk_inventory(std::istream& maps) {
    return layout_inventory(maps, ".apk", {});
}
} // namespace home_layout
