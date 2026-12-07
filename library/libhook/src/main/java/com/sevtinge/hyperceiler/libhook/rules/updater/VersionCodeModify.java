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
package com.sevtinge.hyperceiler.libhook.rules.updater;

import android.os.Build;
import android.text.TextUtils;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class VersionCodeModify extends BaseHook {

    private static final String DEFAULT_VERSION_CODE = "V14.0.22.11.26.DEV";

    private static String getVersionCode() {
        return PrefsBridge.getString("various_updater_miui_version", DEFAULT_VERSION_CODE);
    }

    @Override
    public void init() {
        String originalIncremental = Build.VERSION.INCREMENTAL;
        String initialVersionCode = getVersionCode();
        if (!TextUtils.isEmpty(initialVersionCode)) {
            setStaticObjectField(Build.VERSION.class, "INCREMENTAL", initialVersionCode);
            registerHotReloadCleanup(() -> setStaticObjectField(Build.VERSION.class, "INCREMENTAL", originalIncremental));
        }

        Class<?> applicationClass = findClassIfExists("com.android.updater.Application");
        if (applicationClass != null) {
            findAndHookMethod(applicationClass, "onCreate", new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    String versionCode = getVersionCode();
                    if (!TextUtils.isEmpty(versionCode)) {
                        setStaticObjectField(Build.VERSION.class, "INCREMENTAL", versionCode);
                    }
                }
            });
        }

        IMethodHook propHook = new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object arg0 = param.getArgs()[0];
                if ("ro.mi.os.version.incremental".equals(arg0) || "ro.build.version.incremental".equals(arg0)) {
                    String versionCode = getVersionCode();
                    if (!TextUtils.isEmpty(versionCode)) {
                        param.setResult(versionCode);
                    }
                }
            }
        };
        findAndHookMethod("android.os.SystemProperties", "get", String.class, propHook);
        findAndHookMethod("android.os.SystemProperties", "get", String.class, String.class, propHook);
    }
}
