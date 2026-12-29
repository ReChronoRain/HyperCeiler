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

package com.sevtinge.hyperceiler.libhook.rules.mediaeditor;

import android.os.Build;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class UnlockAigc extends BaseHook {
    private static final String LEGACY_ITEM = "com.miui.mediaeditor.aigc.AISupportItem";
    private Class<?> supportItem;
    private int legacyParameters;

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        // Keep older named classes independent of the obfuscated class search.
        Class<?> legacy = findClassIfExists(LEGACY_ITEM);
        legacyParameters = legacy == null ? 0 : AiDeviceSupport.legacyParameters(legacy);
        if (legacyParameters != 0) {
            supportItem = legacy;
        } else {
            supportItem = optionalMember("AiSupportWithUrlV1", bridge ->
                bridge.findClass(FindClass.create().matcher(ClassMatcher.create()
                    .addMethod(MethodMatcher.create().name("toString").paramCount(0)
                        .returnType(String.class)
                        .usingEqStrings("AISupportItem(module=", ", list=", ", unSupport=", ", url="))
                    .addMethod(MethodMatcher.create().name("<init>")
                        .paramTypes(String.class, String.class, List.class, List.class)
                        .usingEqStrings("module", "url", "list", "unSupport"))
                )).singleOrNull());
        }
        return supportItem != null;
    }

    @Override
    public void init() {
        if (supportItem == null) return;
        if (legacyParameters == 0) {
            findAndHookConstructor(supportItem, String.class, String.class, List.class, List.class,
                new IMethodHook() {
                    @Override public void before(HookParam param) {
                        AiDeviceSupport.includeCurrentDevice(param.getArgs(), Build.DEVICE);
                    }
                });
            return;
        }
        // A missing constructor can return a null hook handle without throwing.
        IMethodHook legacy = new IMethodHook() {
            @Override public void before(HookParam param) {
                param.getArgs()[1] = new ArrayList<>(Collections.singletonList("*"));
                if (param.getArgs().length == 3) param.getArgs()[2] = Collections.emptyList();
            }
        };
        if (legacyParameters == 2) {
            findAndHookConstructor(supportItem, String.class, List.class, legacy);
        } else {
            findAndHookConstructor(supportItem, String.class, List.class, List.class, legacy);
        }
    }
}
