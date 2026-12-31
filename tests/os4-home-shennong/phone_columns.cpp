/* SPDX-License-Identifier: AGPL-3.0-or-later */
#include "../../app/src/main/cpp/targets/home/home_phone_columns.h"

using home_layout::pack_phone_columns;

// 同时核对使能位、列数和非法输入的边界，避免九列被静默改成八列。
static_assert(pack_phone_columns(-1) == 0x101u);
static_assert(pack_phone_columns(4) == 0x401u);
static_assert(pack_phone_columns(8) == 0x801u);
static_assert(pack_phone_columns(9) == 0x901u);
static_assert(pack_phone_columns(10) == 0x901u);

int main() {
    for (int cols = 1; cols <= 9; ++cols) {
        if (pack_phone_columns(cols) != (1u | (static_cast<unsigned>(cols) << 8))) return 1;
    }
}
