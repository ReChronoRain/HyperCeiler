/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once

#include "home_shortcut_actions.h"

namespace home_layout::share_apk {

    bool ready();

    void enqueue(const features::shortcut_actions::SharePackage &package, uint64_t now);

    void service(bool enabled, uint64_t now);

    void reset();

}
