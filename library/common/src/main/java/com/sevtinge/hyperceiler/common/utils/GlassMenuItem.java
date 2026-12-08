/*
 * This file is part of HyperCeiler.
 *
 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.common.utils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

/** One entry of a miuix glass popup menu. Children turn the entry into a submenu. */
public final class GlassMenuItem {
    @NonNull
    public final String title;
    @Nullable
    public final List<GlassMenuItem> children;
    public final boolean selected;
    public final boolean enabled;
    @Nullable
    public final Runnable onClick;

    public GlassMenuItem(@NonNull String title) {
        this(title, null, false, true, null);
    }

    public GlassMenuItem(@NonNull String title, @Nullable List<GlassMenuItem> children) {
        this(title, children, false, true, null);
    }

    public GlassMenuItem(@NonNull String title, @Nullable List<GlassMenuItem> children,
                         boolean selected) {
        this(title, children, selected, true, null);
    }

    public GlassMenuItem(@NonNull String title, @Nullable List<GlassMenuItem> children,
                         boolean selected, @Nullable Runnable onClick) {
        this(title, children, selected, true, onClick);
    }

    public GlassMenuItem(@NonNull String title, @Nullable List<GlassMenuItem> children,
                         boolean selected, boolean enabled, @Nullable Runnable onClick) {
        this.title = title;
        this.children = children;
        this.selected = selected;
        this.enabled = enabled;
        this.onClick = onClick;
    }
}