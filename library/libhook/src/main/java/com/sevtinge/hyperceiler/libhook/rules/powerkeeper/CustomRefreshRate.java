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
package com.sevtinge.hyperceiler.libhook.rules.powerkeeper;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class CustomRefreshRate extends BaseHook {
    private static final String TARGET = "com.miui.powerkeeper.statemachine.DisplayFrameSetting";
    private Method parser;
    private IMethodHook callback;

    @Override
    protected boolean useDexKit() {
        // 原厂名称可用时直接解析，旧版和混淆版本继续按配置键查找。
        Class<?> type = findClassIfExists(TARGET);
        if (type != null) {
            try {
                parser = type.getDeclaredMethod("parseCustomModeSwitchFromDb", String.class);
                callback = switchHook(parser);
            } catch (NoSuchMethodException | LinkageError | SecurityException ignored) {
                return true;
            }
        }
        return callback == null;
    }

    @Override
    protected boolean initDexKit() {
        parser = optionalMember("FucSwitchByString", bridge -> bridge.findMethod(FindMethod.create()
            .matcher(MethodMatcher.create()
                .usingStrings("custom_mode_switch")
                .paramTypes("java.lang.String")
                .returnType(void.class)
            )).singleOrNull());
        callback = switchHook(parser);
        return callback != null;
    }

    static IMethodHook switchHook(Method method) {
        if (method == null || method.getReturnType() != void.class || method.getParameterCount() != 1
            || method.getParameterTypes()[0] != String.class) return null;
        Class<?> owner = method.getDeclaringClass();
        String key = "mIsCustomFpsSwitch";
        try {
            // OS4 的开关是类级字符串。注册前核对类型及可写性，保留字段原有访问权限。
            Field field = owner.getDeclaredField(key);
            int flags = field.getModifiers();
            if (!Modifier.isStatic(flags) || Modifier.isFinal(flags) || field.getType() != String.class) return null;
        } catch (NoSuchFieldException | SecurityException | LinkageError ignored) {
            return null;
        }
        return new IMethodHook() {
            @Override
            public void before(HookParam param) {
                // 沿用原有预置时机，非空配置仍由原厂解析并决定最终值。
                try {
                    setStaticObjectField(owner, key, "true");
                } catch (RuntimeException | LinkageError ignored) {
                    // 框架无法写入时沿用原值，继续执行原厂解析。
                }
            }
        };
    }

    @Override
    public void init() {
        if (callback != null) hookMethod(parser, callback);
    }
}
