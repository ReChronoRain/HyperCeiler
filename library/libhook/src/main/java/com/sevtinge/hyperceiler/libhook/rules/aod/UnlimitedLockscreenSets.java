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
package com.sevtinge.hyperceiler.libhook.rules.aod;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.List;

import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed;

public class UnlimitedLockscreenSets extends BaseHook {
    @Override
    public void init() {
        if (!"com.miui.aod:keyguardeditor".equals(EzXposed.getProcessName())) return;

        var daoClass = findClassIfExists("com.miui.keyguard.editor.data.db.TemplateHistoryDao_Impl");
        var trimClass = findClassIfExists(
            "com.miui.keyguard.editor.data.template.TemplateApiImpl$insertHistoryConfig$2");
        if (daoClass == null || trimClass == null) return;

        Method getOldestHistory;
        Method trimHistory;
        try {
            getOldestHistory = daoClass.getDeclaredMethod("getOldestHistory", int.class);
            trimHistory = trimClass.getDeclaredMethod("invokeSuspend", Object.class);
        } catch (NoSuchMethodException e) {
            return;
        }
        if (getOldestHistory.getReturnType() != List.class
            || trimHistory.getReturnType() != Object.class
            || Modifier.isStatic(getOldestHistory.getModifiers())
            || Modifier.isStatic(trimHistory.getModifiers())) return;

        // Keep the DAO query unchanged except while the editor is automatically trimming history.
        var trimming = new ThreadLocal<Boolean>();
        var trimHandle = chain(trimHistory, call -> {
            Boolean previous = trimming.get();
            trimming.set(true);
            try {
                return call.proceed();
            } finally {
                if (previous == null) trimming.remove();
                else trimming.set(previous);
            }
        });
        if (trimHandle == null) return;

        boolean installed = false;
        try {
            installed = chain(getOldestHistory, call -> {
                if (Boolean.TRUE.equals(trimming.get()) && (int) call.getArg(0) > 0) {
                    return Collections.emptyList();
                }
                return call.proceed();
            }) != null;
        } finally {
            if (!installed) trimHandle.unhook();
        }
    }
}
