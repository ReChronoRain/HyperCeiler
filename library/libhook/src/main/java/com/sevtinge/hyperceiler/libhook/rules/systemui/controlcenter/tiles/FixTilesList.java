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
package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.tiles;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad;

import android.content.Context;

import com.sevtinge.hyperceiler.libhook.R;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool;

import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.Set;

import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed;

public class FixTilesList extends BaseHook {
    private static final String CLASS_MIUI_QS_HOST_ADAPTER =
        "com.android.systemui.qs.pipeline.domain.adapter.MiuiQSHostAdapter";

    private volatile String mCachedFixedTiles;

    @Override
    public void init() {
        if (hookStockTilesWithHost()) return;
        setResReplacement("com.android.systemui", "string", "miui_quick_settings_tiles_stock", R.string.miui_quick_settings_tiles_stock);
        setResReplacement("com.android.systemui", "string", "miui_quick_settings_tiles_stock_pad", R.string.miui_quick_settings_tiles_stock_pad);
    }

    private boolean hookStockTilesWithHost() {
        Class<?> hostClass = findClassIfExists(CLASS_MIUI_QS_HOST_ADAPTER);
        if (hostClass == null) return false;

        Method stockTilesMethod = findMethodExactIfExists(hostClass, "getStockTiles", new Class<?>[0]);
        if (stockTilesMethod == null || stockTilesMethod.getReturnType() != String.class) return false;

        return chain(stockTilesMethod, invocation -> {
            String original = (String) invocation.proceed();
            String fixed = resolveFixedTiles(invocation.getThisObject());
            if (fixed == null || fixed.isEmpty()) return original;
            if (original == null || original.isEmpty()) return fixed;

            // 保留自定义磁贴（如 TileUtils 追加的 custom_*）而不覆盖
            Set<String> existing = new LinkedHashSet<>();
            for (String spec : fixed.split(",")) {
                String trimmed = spec.trim();
                if (!trimmed.isEmpty()) existing.add(trimmed);
            }
            for (String spec : original.split(",")) {
                String trimmed = spec.trim();
                if (trimmed.startsWith("custom_")) {
                    existing.add(trimmed);
                }
            }
            return String.join(",", existing);
        }) != null;
    }

    private String resolveFixedTiles(Object hostAdapter) {
        String cached = mCachedFixedTiles;
        if (cached != null) return cached;
        Context ctx = null;
        if (hostAdapter != null) {
            try {
                ctx = (Context) callMethod(hostAdapter, "getUserContext");
            } catch (Throwable ignored) {
            }
        }
        if (ctx == null) {
            ctx = EzXposed.getAppContextOrNull();
        }
        if (ctx == null) return null;
        int resId = isPad() ? R.string.miui_quick_settings_tiles_stock_pad : R.string.miui_quick_settings_tiles_stock;
        String value = AppsTool.getModuleRes(ctx).getString(resId);
        mCachedFixedTiles = value;
        return value;
    }
}
