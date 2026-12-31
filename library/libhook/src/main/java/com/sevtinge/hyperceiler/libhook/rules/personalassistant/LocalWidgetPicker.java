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

package com.sevtinge.hyperceiler.libhook.rules.personalassistant;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

import java.lang.reflect.Method;

import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed;
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public final class LocalWidgetPicker extends BaseHook {
    private Method mEmitMethod;
    private HyperOsWidgetResponse mResponse;
    private LocalWidgetAppList mAppList;

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        // Match the typed collector, not its erased bridge or Kotlin's generated class number.
        mEmitMethod = optionalMember("PickerDetailEmit", bridge -> bridge.findMethod(FindMethod.create()
            .matcher(MethodMatcher.create()
                .usingStrings("getPickerDetailList: responseCode")
                .paramCount(2)
                .returnType(Object.class)))
            .singleOrNull());
        if (mEmitMethod == null || mEmitMethod.isBridge()) return false;

        Class<?> detail = optionalMember("WidgetDetailModel", bridge -> bridge.findClass(FindClass.create()
            .matcher(ClassMatcher.create().addMethod(MethodMatcher.create()
                .name("<init>")
                .paramCount(23)
                .usingStrings("implUniqueCode", "abilityCode", "appDownloadUrl"))))
            .singleOrNull());
        if (detail == null) return false;
        mResponse = HyperOsWidgetResponse.resolve(mEmitMethod.getParameterTypes()[0], detail);
        Method finishList = optionalMember("PickerAppListFinish", bridge -> bridge.findMethod(FindMethod.create()
            .matcher(MethodMatcher.create()
                .usingStrings("classic_widget_entry", "moveClassicWidgetEntryToEnd: appended classic widget entry")
                .paramCount(0)))
            .singleOrNull());
        Class<?> appItem = optionalMember("PickerAppListModel", bridge -> bridge.findClass(FindClass.create()
            .matcher(ClassMatcher.create().addMethod(MethodMatcher.create()
                .name("<init>")
                .paramCount(10)
                .usingStrings("expansionType", "appPackage", "appName", "appIcon", "appNamePinyin"))))
            .singleOrNull());
        if (finishList != null && appItem != null) {
            mAppList = LocalWidgetAppList.resolve(finishList.getDeclaringClass(), appItem);
        }
        return mResponse != null;
    }

    @Override
    public void init() {
        if (mAppList != null) mAppList.install();
        hookMethod(mEmitMethod, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                mResponse.replaceIfMissing(EzXposed.getAppContextOrNull(), param.getArgs());
            }
        });
    }
}
