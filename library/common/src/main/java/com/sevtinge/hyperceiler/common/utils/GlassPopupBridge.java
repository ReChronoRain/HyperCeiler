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

import android.view.View;
import android.app.Activity;
import android.content.Context;
import java.util.function.Consumer;

import androidx.annotation.Nullable;

import java.util.List;
import java.util.function.IntConsumer;

/**
 * Lets View-based UI hand popup/dropdown work to the app's miuix glass renderer.
 * The renderer lives in the application module; the common module only owns the contract.
 */
public final class GlassPopupBridge {
    /** @return true when the renderer took over, false when the caller should keep its View popup. */
    public interface Host {
        void bindBackButton(Activity activity);

        void bindToolbarActions(Activity activity);

        boolean showDialog(Context context, String title, @Nullable String message, String[] choices,
                           boolean[] initialSelection, boolean multiSelect, boolean showCancel, String confirmLabel, Consumer<int[]> onConfirm);

        boolean showDropdown(View anchor, CharSequence[] entries, int selectedIndex, IntConsumer onSelected);

        boolean showMenu(View anchor, List<GlassMenuItem> items);
    }

    @Nullable
    private static volatile Host sHost;

    private GlassPopupBridge() {}

    public static void install(@Nullable Host host) {
        sHost = host;
    }

    public static void bindBackButton(Activity activity) {
        Host host = sHost;
        if (host != null) host.bindBackButton(activity);
    }

    public static void bindToolbarActions(Activity activity) {
        Host host = sHost;
        if (host != null) host.bindToolbarActions(activity);
    }

    public static boolean isAvailable() {
        return sHost != null;
    }

    public static boolean showDialog(Context context, String title, @Nullable String message,
                                     String[] choices, boolean multiSelect, String confirmLabel,
                                     Consumer<int[]> onConfirm) {
        Host host = sHost;
        return host != null && host.showDialog(context, title, message, choices, new boolean[0], multiSelect, true, confirmLabel, onConfirm);
    }

    public static boolean showMultiChoice(Context context, String title, String message, String[] labels,
                                          boolean[] selected, String confirmLabel, Consumer<int[]> onConfirm) {
        Host host = sHost;
        return host != null && host.showDialog(context, title, message, labels, selected, true, true, confirmLabel, onConfirm);
    }

    public static boolean showNotice(Context context, String title, @Nullable String message, Runnable onConfirm) {
        Host host = sHost;
        return host != null && host.showDialog(context, title, message, new String[0], new boolean[0], false, false,
            context.getString(android.R.string.ok), ignored -> onConfirm.run());
    }

    public static boolean showDropdown(View anchor, CharSequence[] entries, int selectedIndex,
                                       IntConsumer onSelected) {
        Host host = sHost;
        return host != null && host.showDropdown(anchor, entries, selectedIndex, onSelected);
    }

    public static boolean showMenu(View anchor, List<GlassMenuItem> items) {
        Host host = sHost;
        return host != null && host.showMenu(anchor, items);
    }
}