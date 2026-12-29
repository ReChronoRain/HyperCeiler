/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once

#include "home_shortcut_actions.h"

namespace home_layout::share_apk {

    // Matches HomeShareApkProtocol's probe reply.
    enum class Mode : int32_t { unavailable = 0, export_file = 1, launcher = 2 };

    Mode mode();

    void enqueue(const features::shortcut_actions::SharePackage &package, uint64_t now);

    void service(bool enabled, uint64_t now, uint64_t revision);

    void reset();

}
