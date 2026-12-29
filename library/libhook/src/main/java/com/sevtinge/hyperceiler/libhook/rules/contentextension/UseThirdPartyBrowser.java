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

import android.app.SearchManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Method;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class UseThirdPartyBrowser extends BaseHook {

    @Override
    public void init() {
        Class<?> utils = findClassIfExists(LinkOpenMode.APPS_UTILS);
        if (utils == null) return;
        Method search = findMethodExactIfExists(utils, "openGlobalSearch", Context.class, String.class, String.class);
        if (search == null || search.getReturnType() != void.class) return;
        hookMethod(search, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                if (param.isSkipped() || param.getHasThrowable()
                        || !(param.getArgs()[0] instanceof Context context)
                        || !(param.getArgs()[1] instanceof String query) || query.isEmpty()) return;
                Intent intent = new Intent(Intent.ACTION_WEB_SEARCH).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    // Probe only the action. No search term or caller metadata is needed.
                    ResolveInfo handler = context.getPackageManager().resolveActivity(
                            intent, PackageManager.MATCH_DEFAULT_ONLY);
                    if (handler == null || handler.activityInfo == null) return;
                    context.startActivity(intent.putExtra(SearchManager.QUERY, query));
                } catch (RuntimeException unavailable) {
                    // Keep native handling on a failed lookup or rejected launch. No input logs.
                    return;
                }
                // Suppress the original only after the framework accepts the request.
                param.setResult(null);
            }
        });
    }
}
