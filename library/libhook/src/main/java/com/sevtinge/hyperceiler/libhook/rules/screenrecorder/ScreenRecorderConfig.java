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
package com.sevtinge.hyperceiler.libhook.rules.screenrecorder;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.dexkit.IDexKit;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;
import org.luckypray.dexkit.result.base.BaseData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class ScreenRecorderConfig extends BaseHook {
    private Method mFrameMethod;
    private Method mBitRateMethod;
    private final AtomicBoolean mFrameArrayPatched = new AtomicBoolean(false);
    private final AtomicBoolean mBitRateArrayPatched = new AtomicBoolean(false);

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        mFrameMethod = requiredMember("Frame", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                MethodData methodData = bridge.findMethod(FindMethod.create()
                        .matcher(MethodMatcher.create()
                                .usingStrings("Error when set frame value, maxValue = ")
                        )).singleOrNull();
                return methodData;
            }
        });
        mBitRateMethod = requiredMember("BitRate", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                MethodData methodData = bridge.findMethod(FindMethod.create()
                        .matcher(MethodMatcher.create()
                                .usingStrings("defaultBitRate = ")
                        )).singleOrNull();
                return methodData;
            }
        });
        return true;
    }

    @Override
    public void init() {
        hookMethod(mFrameMethod, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                try {
                    param.getArgs()[0] = 1200;
                    param.getArgs()[1] = 1;

                    if (!mFrameArrayPatched.compareAndSet(false, true)) {
                        return;
                    }
                    Field[] fields = param.getExecutable().getDeclaringClass().getDeclaredFields();
                    for (Field field : fields) {
                        field.setAccessible(true);
                        if (Modifier.isFinal(field.getModifiers())) {
                            Object value = field.get(null);
                            if (value instanceof int[] intArray) {
                                if (Arrays.equals(intArray, new int[]{15, 24, 30, 48, 60, 90})) {
                                    field.set(null, new int[]{15, 24, 30, 48, 60, 90, 120, 144});
                                    break;
                                }
                            }
                        }
                    }
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
            }
        });

        hookMethod(mBitRateMethod, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                try {
                    param.getArgs()[0] = 1200;
                    param.getArgs()[1] = 1;

                    if (!mBitRateArrayPatched.compareAndSet(false, true)) {
                        return;
                    }
                    Field[] fields = param.getExecutable().getDeclaringClass().getDeclaredFields();
                    for (Field field : fields) {
                        field.setAccessible(true);
                        if (Modifier.isFinal(field.getModifiers())) {
                            Object value = field.get(null);
                            if (value instanceof int[] intArray) {
                                if (Arrays.equals(intArray, new int[]{200, 100, 50, 32, 24, 16, 8, 6, 4, 1})) {
                                    field.set(null, new int[]{1200, 800, 400, 200, 100, 50, 32, 24, 16, 8, 6, 4, 1});
                                    break;
                                }
                            }
                        }
                    }
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
    }
}
