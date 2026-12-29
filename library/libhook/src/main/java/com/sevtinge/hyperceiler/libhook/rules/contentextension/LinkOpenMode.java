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
package com.sevtinge.hyperceiler.libhook.rules.contentextension;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Method;

import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class LinkOpenMode extends BaseHook {
    static final String APPS_UTILS = "com.miui.contentextension.utils.AppsUtils";
    private static final String MI_BROWSER = "com.android.browser";
    private static final String WEB = "mibrowser://home?origin=contentextension&web_url=";

    @Override
    public void init() {
        Class<?> utils = findClassIfExists(APPS_UTILS);
        if (utils == null) return;
        int mode = PrefsBridge.getStringAsInt("content_extension_link_open_mode", 0);
        if (mode != 0 && mode != 2) return;

        // On OS4 both the string overload and the browser helper run as part
        // of one recommendation. Rewrite only the final factory result.
        boolean found = false;
        for (Method method : utils.getDeclaredMethods()) {
            if (!method.getName().equals("generateOpenIntent") || method.getReturnType() != Intent.class) continue;
            Class<?>[] types = method.getParameterTypes();
            if (types.length != 2 || types[0] != Context.class || !isRecommendation(types[1])) continue;
            found = true;
            hookMethod(method, new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    if (param.getArgs()[0] instanceof Context context && param.getArgs()[1] != null) {
                        route(param, context, mode, true);
                    }
                }
            });
        }
        if (found || !PrefsBridge.getBoolean("content_extension_browser")) return;

        // Older hosts may expose only the single-string helper.
        Method browser = findMethodExactIfExists(utils, "getIntentWithBrowser", String.class);
        if (browser == null || browser.getReturnType() != Intent.class) return;
        hookMethod(browser, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Context context = EzXposed.getAppContextOrNull();
                if (context != null) route(param, context, mode, false);
            }
        });
    }

    private static void route(HookParam param, Context context, int mode, boolean recommendation) {
        if (param.isSkipped() || param.getHasThrowable() || !(param.getResult() instanceof Intent stock)) return;
        Intent candidate = webIntent(stock, mode);
        if (candidate == null) return;
        boolean freeform = recommendation && PrefsBridge.getBoolean("system_framework_freeform_jump")
                && PrefsBridge.getBoolean("system_framework_freeform_content_extension");
        if (!freeform && candidate == stock) return;

        ResolveInfo resolved;
        try {
            resolved = context.getPackageManager().resolveActivity(candidate, PackageManager.MATCH_DEFAULT_ONLY);
        } catch (RuntimeException unavailable) {
            return;
        }
        if (resolved == null || resolved.activityInfo == null) return;
        String target = resolved.activityInfo.packageName;
        if (target == null || target.isEmpty() || (mode == 2 && !MI_BROWSER.equals(target))) return;
        if (candidate != stock) param.setResult(candidate);
        if (freeform && !"android".equals(target)) {
            Intent hint = new Intent(ACTION_PREFIX + "SetFreeFormPackage");
            hint.putExtra("package", target);
            try {
                context.sendBroadcast(hint);
            } catch (RuntimeException ignored) {
                // A failed optional hint must not interfere with the caller's dispatch.
            }
        }
    }

    // Accept older model class names with the same public interface.
    private static boolean isRecommendation(Class<?> type) {
        try {
            return type.getMethod("getIntent").getReturnType() == String.class
                    && type.getMethod("getDetailUrl").getReturnType() == String.class;
        } catch (NoSuchMethodException | SecurityException absent) {
            return false;
        }
    }

    // Only the host's exact web wrapper or a plain implicit HTTP(S) view.
    // Explicit app links, grants and non-web actions stay with the host.
    private static Intent webIntent(Intent stock, int mode) {
        if (!Intent.ACTION_VIEW.equals(stock.getAction()) || stock.getComponent() != null
                || stock.getPackage() != null || stock.getSelector() != null || stock.getData() == null
                || stock.getType() != null || stock.getClipData() != null
                || (stock.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)) != 0) return null;
        Uri data = stock.getData();
        String source = data.toString();
        boolean wrapped = source.startsWith(WEB);
        if (wrapped) {
            String encoded = source.substring(WEB.length());
            String decoded = Uri.decode(encoded);
            if (!Uri.encode(decoded).equals(encoded)) return null;
            data = Uri.parse(decoded);
        }
        if (!("https".equalsIgnoreCase(data.getScheme()) || "http".equalsIgnoreCase(data.getScheme()))
                || TextUtils.isEmpty(data.getHost())) return null;
        if (mode == 0 && !wrapped) return stock;
        // Never send unrelated extras to a new handler. Both known builds use
        // only these two booleans for the host's recommendation UI.
        try {
            Bundle extras = stock.getExtras();
            if (extras != null) {
                for (String key : extras.keySet()) {
                    if (!"activity_resizeable".equals(key) && !"canOpenWithApp".equals(key)) return null;
                    if (!(extras.get(key) instanceof Boolean)) return null;
                }
            }
        } catch (RuntimeException invalidExtras) {
            return null;
        }
        Intent target = new Intent(stock).setData(data);
        if (mode == 2) target.setPackage(MI_BROWSER);
        return target;
    }
}
