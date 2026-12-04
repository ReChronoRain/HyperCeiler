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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery;

import android.widget.TextView;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.dexkit.IDexKitList;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.BaseDataList;
import org.luckypray.dexkit.result.ClassDataList;
import org.luckypray.dexkit.result.MethodDataList;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class PowerConsumptionRanking extends BaseHook {
    private List<Class<?>> mMatcher1ClazzList;
    private List<Method> mMiuiVersionCodeMethods;
    private final AtomicBoolean mRuntimeHooksInstalled = new AtomicBoolean(false);

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        mMatcher1ClazzList = requiredMemberList("Matcher1Clazz", new IDexKitList() {
            @Override
            public BaseDataList dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                ClassDataList clazzData = bridge.findClass(
                        FindClass.create()
                                .matcher(ClassMatcher.create()
                                        .usingStrings("%d %s %d %s")
                                )
                );
                return clazzData;
            }
        });
        mMiuiVersionCodeMethods = requiredMemberList("MiuiVersionCode", new IDexKitList() {
            @Override
            public BaseDataList dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                MethodDataList methodData = bridge.findMethod(FindMethod.create()
                        .matcher(MethodMatcher.create()
                                .declaredClass(ClassMatcher.create()
                                        .usingStrings("ro.miui.ui.version.code"))
                                .usingNumbers(9)
                                .returnType(boolean.class)
                        )
                );
                return methodData;
            }
        });
        return true;
    }

    @Override
    public void init() {
        for (Class<?> clazz : mMatcher1ClazzList) {
            XposedLog.d(TAG, getPackageName(), "Current hooking clazz is " + clazz);
            try {
                hookAllConstructors(clazz, new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        installRuntimeHooksOnce();
                    }
                });
            } catch (Exception ignored) {
            }
        }
    }

    private void installRuntimeHooksOnce() {
        if (!mRuntimeHooksInstalled.compareAndSet(false, true)) {
            return;
        }
        findAndHookMethod(TextView.class, "setText", CharSequence.class, TextView.BufferType.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object textObj = param.getArgs()[0];
                if (textObj instanceof CharSequence seq && containsDoubleSpacePipe(seq)) {
                    param.getArgs()[0] = seq.toString().replace("  |", " |");
                }
            }
        });
        IMethodHook returnFalse = returnConstant(false);
        for (Method method : mMiuiVersionCodeMethods) {
            XposedLog.d(TAG, getPackageName(), "Current hooking method is " + method);
            try {
                hookMethod(method, returnFalse);
            } catch (Exception ignore) {
            }
        }
    }

    private static boolean containsDoubleSpacePipe(CharSequence seq) {
        int len = seq.length();
        for (int i = 0; i <= len - 3; i++) {
            if (seq.charAt(i) == ' ' && seq.charAt(i + 1) == ' ' && seq.charAt(i + 2) == '|') {
                return true;
            }
        }
        return false;
    }
}
