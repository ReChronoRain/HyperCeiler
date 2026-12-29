/* SPDX-License-Identifier: AGPL-3.0-or-later */
#pragma once

// 与手机桌面布局页的列数范围对齐，初始化、刷新和两个汇编入口共用同一上限。
#define HC_HOME_PHONE_MAX_COLUMNS 9

#ifndef __ASSEMBLER__
#include <algorithm>
#include <cstdint>

namespace home_layout {
constexpr uint32_t pack_phone_columns(int columns) {
    return 1u | (static_cast<uint32_t>(std::clamp(columns, 1, HC_HOME_PHONE_MAX_COLUMNS)) << 8);
}
}
#endif
