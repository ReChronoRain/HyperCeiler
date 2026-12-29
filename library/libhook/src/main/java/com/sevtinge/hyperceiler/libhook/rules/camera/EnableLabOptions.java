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
package com.sevtinge.hyperceiler.libhook.rules.camera;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.dexkit.IDexKit;

import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool;
import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;
import org.luckypray.dexkit.result.base.BaseData;

import java.lang.reflect.Method;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class EnableLabOptions extends BaseHook {
    private Method mLabOptionsMethod;
    private LabOptionsTarget target;

    @Override
    protected boolean useDexKit() {
        // Install before the other camera rules start parallel DexKit work.
        target = LabOptionsTarget.resolve(AppsTool.getPackageVersionCode(getLpparam()), getClassLoader());
        if (target == null) return true;
        mLabOptionsMethod = target.property;
        return false;
    }

    @Override
    protected boolean initDexKit() {
        mLabOptionsMethod = requiredMember("LabOptions", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                MethodData methodData = bridge.findMethod(FindMethod.create()
                        .matcher(MethodMatcher.create()
                                .usingStrings("getBoolean", "SystemProperties", "Exception while getting system property: ")
                        )).singleOrNull();
                return methodData;
            }
        });
        return true;
    }

    @Override
    public void init() {
        hookMethod(mLabOptionsMethod, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                if ("camera.lab.options".equals(param.getArgs()[0])) param.setResult(true);
            }
        });

        if (target == null) return;
        // Preloaded camera processes may already have cached the old value. The
        // flag belongs to the camera process and is never written to system properties.
        hookMethod(target.buildTabs, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                try {
                    if (!target.labFlag.getBoolean(null)) {
                        setStaticBooleanField(target.labFlag.getDeclaringClass(), target.labFlag.getName(), true);
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                    // Leave the original settings activity and the property hook intact.
                }
            }
        });
    }
}
