/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once

namespace home_slideup {

// Dynamically resolves the OS4 launcher's libapp.so mapping and .gnu_debugdata
// symbols (zero hardcoded APK offsets, patch addresses, or Dart class IDs),
// verifies all region-gate instructions and onTouchEvent invariants before
// writing, and installs the five region-gate patches plus the Dart ABI touch
// hook on a background worker thread so the linker lock is never blocked.
// `hook` is the LSPosed inline-hook entry.
void install(int (*hook)(void *, void *, void **));
void install_now(int (*hook)(void *, void *, void **));
void set_enabled(bool enabled);
bool enabled();

}  // namespace home_slideup
