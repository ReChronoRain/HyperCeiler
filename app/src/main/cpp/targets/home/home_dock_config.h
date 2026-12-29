/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once
#include <cstdint>

namespace home_dock {
struct Config {
    bool available=false,enabled=false;
    int32_t mode=1;uint32_t color=0;
    int32_t height=150,margin=25,bottom=15,radius=30,night=0,style=0;
    static constexpr int32_t kColorMode = 4;
    constexpr uint32_t tint(bool dark) const {
        if (mode == kColorMode) return color;
        if (mode == 3) return dark ? 0x18505050u : 0x18ffffffu;
        return dark ? 0x66505050u : 0x66ffffffu;
    }
    constexpr int32_t blur_radius() const { return mode == kColorMode ? 0 : 120; }
    bool operator==(const Config&)const=default;
};
}
