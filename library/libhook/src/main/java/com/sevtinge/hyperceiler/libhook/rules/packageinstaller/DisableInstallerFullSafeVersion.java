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
package com.sevtinge.hyperceiler.libhook.rules.packageinstaller;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.dexkit.IDexKit;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.FindField;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.FieldMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.FieldData;
import org.luckypray.dexkit.result.MethodData;
import org.luckypray.dexkit.result.base.BaseData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class DisableInstallerFullSafeVersion extends BaseHook {
    private Method mIsFullSafeVersionMethod;
    private Method mIsFullSecurityProtectVersionMethod;
    private Field mFullSecurityProtectVersionField;

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        mIsFullSafeVersionMethod = requiredMember("IsFullSafeVersion", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                MethodData methodData = bridge.findMethod(FindMethod.create()
                        .matcher(MethodMatcher.create()
                                .usingStrings("installer_full_safe_version")
                                .returnType(boolean.class)
                        )).singleOrNull();
                return methodData;
            }
        });
        // PackageInstaller 5.5.9+ (OS4) replaced FullSafeHelper's final boolean field
        // with a lazy Boolean cache populated by this Settings reader ("full_security_protect_version").
        mIsFullSecurityProtectVersionMethod = optionalMember("IsFullSecurityProtectVersion", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                MethodData methodData = bridge.findMethod(FindMethod.create()
                        .matcher(MethodMatcher.create()
                                .usingStrings("full_security_protect_version")
                                .returnType(boolean.class)
                        )).singleOrNull();
                return methodData;
            }
        });
        if (mIsFullSecurityProtectVersionMethod == null) {
            mFullSecurityProtectVersionField = optionalMember("FullSecurityProtectVersion", new IDexKit() {
                @Override
                public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                    FieldData fieldData = bridge.findClass(FindClass.create()
                        .matcher(
                                ClassMatcher.create().addUsingString("FullSafeHelper")
                        )
                    ).findField(FindField.create()
                        .matcher(
                            FieldMatcher.create()
                                .type(boolean.class)
                                .modifiers(Modifier.FINAL)
                        )).singleOrNull();
                    return fieldData;
                }
            });
        }
        return true;
    }

    @Override
    public void init() {
        hookMethod(mIsFullSafeVersionMethod, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.setResult(false);
            }
        });
        if (mIsFullSecurityProtectVersionMethod != null) {
            hookMethod(mIsFullSecurityProtectVersionMethod, new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    param.setResult(false);
                }
            });
        }
        if (mFullSecurityProtectVersionField != null) {
            com.sevtinge.hyperceiler.libhook.base.BaseHook.setStaticBooleanField(mFullSecurityProtectVersionField.getDeclaringClass(), mFullSecurityProtectVersionField.getName(), false);
        }
    }
}
