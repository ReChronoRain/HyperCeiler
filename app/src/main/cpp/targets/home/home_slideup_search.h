/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once
#include <cstdint>

namespace home_slideup {

// RELEASE-8.01.03.1036-261123-12141725-R (versionCode 801031036), arm64-v8a.
// HYOS maps the stored lib/arm64-v8a/libapp.so ZIP entry in place at this offset.
constexpr uint64_t kLibAppEntryOffset = 0x18d8000ULL;
constexpr uint64_t kLibAppEntrySize = 0x1fcce38ULL;

// Waits for the launcher's libapp.so mapping (bounded, ~60 s), verifies the
// shipped instruction words of RELEASE-8.01.03.1036 and installs the five
// region-gate patches plus the Dart ABI touch hook. `hook` is the LSPosed
// inline-hook entry; returns true when the feature is active in this process.
bool install(int (*hook)(void *, void *, void **));
void set_enabled(bool enabled);
bool enabled();
bool install_now(int (*hook)(void *, void *, void **));

}  // namespace home_slideup
