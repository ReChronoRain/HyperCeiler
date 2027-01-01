/*
 * This file is part of HyperCeiler.

 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.

 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.

 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.

 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.various.clipboard;

/** 只在执行当前写入的线程内生效，嵌套调用退出后仍保留外层状态。 */
final class ClipboardWriteScope {
    private final ThreadLocal<Integer> depth = new ThreadLocal<>();

    void enter() {
        Integer current = depth.get();
        depth.set(current == null ? 1 : current + 1);
    }

    void exit() {
        Integer current = depth.get();
        if (current == null || current <= 1) {
            depth.remove();
        } else {
            depth.set(current - 1);
        }
    }

    boolean active() {
        return depth.get() != null;
    }
}
