/* SPDX-License-Identifier: AGPL-3.0-or-later */
// WP2 step 2 (2026-12-27): runtime image identity resolution for plan dispatch.
//
// Resolves the Dart image backing the current load bias, hashes it once and
// returns which pinned plan variant (if any) the hash matches. Step 1 only
// reported this identity to logcat; step 2 lets execute() dispatch on it.
//
// Two lookup stages, one per build configuration:
//   1. a named libapp.so mapping (extracted-library installation);
//   2. any file-backed mapping - typically the launcher APK, where libapp.so
//      is a stored zip entry and therefore never appears as a standalone
//      named mapping - resolved through the container's central directory.
// The canary build keeps its direct report_stored(entry) path unchanged.
#pragma once
#include "targets/systemui/ambient_sha256.h"
#include "nativehook/native_image.h"

#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>

#ifdef __ANDROID__
#include <android/log.h>
#define HOME_IMAGE_LOG(...) \
    __android_log_print(ANDROID_LOG_INFO, "HyperCeiler.HomeLayout", __VA_ARGS__)
#else
#define HOME_IMAGE_LOG(...) ((void)0)
#endif

namespace home_startup {
namespace image_identity {
namespace {

struct KnownImage {
    const char *label;
    char sha[65];
};

// Pinned variants observed to date. Extend when a new launcher image is
// pinned; an unmatched hash resolves to "unknown" and cannot select a plan.
constexpr KnownImage kKnown[] = {
    {"device", "83b9b818ca00f896edffee283e77cf2ec165e1e86b95b50922475a1f2235e3d0"},
    {"s44", "a37339e922e0dbebda37d0e10aba599bdec449a0bb8d170305b6cb7d5cfec992"},
    {"402", "c68b62dd4cbceb89b26e21ba7eb030a4422392da45cf40c21fae0c6d1d72085a"},
    {"405", "1b3b5425aa91db4d296ca021cf836749a2a2acf74f3b8bb636609a924f21ce01"},
};

// Resolved runtime identity of the image backing `bias`. `resolved` is false
// when no inspectable file mapping (and no stored libapp.so entry inside one)
// could be found; `label` then stays "unknown" and startup must decline.
struct Identity {
    bool resolved = false;
    char sha[65] = {0};
    long long size = 0;
    const char *label = "unknown";
};

// The file-backed mapping containing `bias`, or nothing when the mapping is
// anonymous. Returns that segment's file path.
[[maybe_unused]] bool find_mapping_path(uintptr_t bias, char *out, size_t capacity) {
    FILE *maps = std::fopen("/proc/self/maps", "re");
    if (maps == nullptr) return false;
    bool found = false;
    char line[1024];
    while (!found && std::fgets(line, sizeof(line), maps) != nullptr) {
        char *newline = std::strchr(line, '\n');
        if (newline != nullptr) *newline = '\0';
        unsigned long long begin = 0, end = 0, offset = 0, inode = 0;
        int position = 0;
        char perms[8] = {0}, device[32] = {0};
        // Layout: "start-end perms offset dev inode path"; dev holds no space.
        if (std::sscanf(line, "%llx-%llx %7s %llx %31s %llu %n",
                &begin, &end, perms, &offset, device, &inode, &position) < 6) continue;
        (void)offset;
        (void)inode;
        char *path = line + position;
        while (*path == ' ') ++path;
        if (*path == '\0') continue;  // anonymous mapping
        if (bias < begin || bias >= end) continue;
        const size_t length = std::strlen(path);
        if (length + 1 > capacity) break;
        std::memcpy(out, path, length + 1);
        found = true;
    }
    std::fclose(maps);
    return found;
}

// The Dart load bias is the libapp.so load base, so the mapping containing it
// is the image's first file-backed segment. Return that segment's path only
// when it names a standalone libapp.so file; a container path (APK) is not a
// named mapping and is handled by resolve()'s second stage.
[[maybe_unused]] bool find_image_path(uintptr_t bias, char *out, size_t capacity) {
    if (!find_mapping_path(bias, out, capacity)) return false;
    const size_t length = std::strlen(out);
    return length >= 9 && std::strcmp(out + length - 9, "libapp.so") == 0;
}

// Hash one raw byte range of an open file; the caller owns the FILE*.
// Pinned images are 29-33 MB; the buffer is transient and released.
[[maybe_unused]] const char *hash_range(FILE *file, long long offset, long long size, char out_sha[65], long long *out_size) {
    if (size <= 0 || size > (128LL * 1024 * 1024)) return "bad-size";
    if (std::fseek(file, static_cast<long>(offset), SEEK_SET) != 0) return "seek-failed";
    uint8_t *buffer = static_cast<uint8_t *>(std::malloc(static_cast<size_t>(size)));
    if (buffer == nullptr) return "oom";
    const size_t read = std::fread(buffer, 1, static_cast<size_t>(size), file);
    if (read != static_cast<size_t>(size)) { std::free(buffer); return "short-read"; }
    const auto digest = ambient_os4::sha256(buffer, static_cast<size_t>(size));
    std::free(buffer);
    static const char kHex[] = "0123456789abcdef";
    for (int i = 0; i < 32; ++i) {
        const uint8_t byte = digest[static_cast<size_t>(i)];
        out_sha[2 * i] = kHex[byte >> 4];
        out_sha[2 * i + 1] = kHex[byte & 0xf];
    }
    out_sha[64] = '\0';
    *out_size = size;
    return nullptr;
}

// One-shot whole-file SHA-256.
[[maybe_unused]] const char *hash_file(const char *path, char out_sha[65], long long *out_size) {
    FILE *file = std::fopen(path, "rb");
    if (file == nullptr) return "open-failed";
    std::fseek(file, 0, SEEK_END);
    const long long size = std::ftell(file);
    const char *failure = hash_range(file, 0, size, out_sha, out_size);
    std::fclose(file);
    return failure;
}

[[maybe_unused]] const char *match_label(const char sha[65]) {
    for (const auto &known : kKnown)
        if (std::strcmp(known.sha, sha) == 0) return known.label;
    return "unknown";
}

// Called at most once per execute() from the HYOS backend companion after the
// load bias is bound. Logs the runtime identity in the step-1 report() format
// (stage-1) or the report_stored() format (stage-2 container) so existing
// logcat audits remain comparable, and returns the resolved identity for plan
// dispatch. Never fabricates a label: any lookup or hash failure yields
// resolved=false / "unknown" and the caller declines the startup plan.
[[maybe_unused]] Identity resolve(uintptr_t bias) noexcept {
    Identity identity{};
    char path[768] = {0};
    bool stored = false;
    uint64_t entry_offset = 0, entry_size = 0;
    if (find_image_path(bias, path, sizeof(path))) {
        // Stage 1: a standalone libapp.so mapping.
    } else if (find_mapping_path(bias, path, sizeof(path))) {
        // Stage 2: a container mapping (launcher APK) with exactly one stored
        // libapp.so entry; for a stored entry those bytes are the image.
        if (const auto entry = nhk::zip_stored_entry(path, "libapp.so")) {
            stored = true;
            entry_offset = entry->first;
            entry_size = entry->second;
        } else {
            HOME_IMAGE_LOG("image identity stage=lookup reason=no-stored-libapp-entry bias=0x%llx path=%s",
                static_cast<unsigned long long>(bias), path);
            return identity;
        }
    } else {
        HOME_IMAGE_LOG("image identity stage=lookup reason=no-named-libapp-mapping bias=0x%llx",
            static_cast<unsigned long long>(bias));
        return identity;
    }

    char sha[65] = {0};
    long long size = 0;
    const char *failure = nullptr;
    if (stored) {
        FILE *file = std::fopen(path, "rb");
        if (file == nullptr) {
            HOME_IMAGE_LOG("image identity stage=open reason=open-failed path=%s", path);
            return identity;
        }
        failure = hash_range(file, static_cast<long long>(entry_offset),
            static_cast<long long>(entry_size), sha, &size);
        std::fclose(file);
        if (failure != nullptr) {
            HOME_IMAGE_LOG("image identity stage=hash reason=%s path=%s entry=0x%llx",
                failure, path, static_cast<unsigned long long>(entry_offset));
            return identity;
        }
        identity.label = match_label(sha);
        HOME_IMAGE_LOG("image identity sha256=%s size=%lld match=%s path=%s entry=0x%llx source=zip-stored-entry",
            sha, size, identity.label, path, static_cast<unsigned long long>(entry_offset));
    } else {
        failure = hash_file(path, sha, &size);
        if (failure != nullptr) {
            HOME_IMAGE_LOG("image identity stage=hash reason=%s path=%s", failure, path);
            return identity;
        }
        identity.label = match_label(sha);
        HOME_IMAGE_LOG("image identity sha256=%s size=%lld match=%s path=%s",
            sha, size, identity.label, path);
    }
    std::memcpy(identity.sha, sha, 65);
    identity.size = size;
    identity.resolved = true;
    return identity;
}

// Canary counterpart of resolve(): the launcher maps libapp.so out of a stored
// zip entry inside the launcher APK, so no mapping path ends in "libapp.so"
// and find_image_path() cannot apply. Hash the entry byte range directly;
// for a stored entry those bytes are the image file itself (verified against
// the device pin on 2026-12-27: entry 0x1890000+0x1f379f0 of base.apk ==
// libapp_device.so == the "device" row of kKnown).
[[maybe_unused]] void report_stored(const char *path, uint64_t entry_offset, uint64_t entry_size) noexcept {
    FILE *file = std::fopen(path, "rb");
    if (file == nullptr) {
        HOME_IMAGE_LOG("image identity stage=open reason=open-failed path=%s", path);
        return;
    }
    char sha[65] = {0};
    long long size = 0;
    const char *failure = hash_range(file, static_cast<long long>(entry_offset),
        static_cast<long long>(entry_size), sha, &size);
    std::fclose(file);
    if (failure != nullptr) {
        HOME_IMAGE_LOG("image identity stage=hash reason=%s path=%s entry=0x%llx",
            failure, path, static_cast<unsigned long long>(entry_offset));
        return;
    }
    HOME_IMAGE_LOG("image identity sha256=%s size=%lld match=%s path=%s entry=0x%llx source=zip-stored-entry",
        sha, size, match_label(sha), path, static_cast<unsigned long long>(entry_offset));
}

} // namespace
} // namespace image_identity
} // namespace home_startup
