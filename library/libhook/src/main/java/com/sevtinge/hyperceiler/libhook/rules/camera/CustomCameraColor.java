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

package com.sevtinge.hyperceiler.libhook.rules.camera;

import android.graphics.Canvas;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.dexkit.IDexKit;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindField;
import org.luckypray.dexkit.query.FindMethod;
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

public class CustomCameraColor extends BaseHook {
    private Method mTintGetter;
    private Method mCameraColorGetterMethod;
    private Field mCameraColorField;

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        // Camera 6.6 and 6.7 compute the accent color without a shared static
        // color field. These views all call the same static getter.
        mTintGetter = optionalMember("CameraUiTintGetterV1", bridge ->
            bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                .modifiers(Modifier.STATIC).paramCount(0).returnType(int.class)
                .addCaller(MethodMatcher.create().declaredClass("com.android.camera.customization.BGTintTextView")
                    .name("onDraw").paramTypes(Canvas.class).returnType(void.class))
                .addCaller(MethodMatcher.create().declaredClass("com.android.camera.ui.ColorActivateTextView")
                    .name("setActivated").paramTypes(boolean.class).returnType(void.class))
                .addCaller(MethodMatcher.create().declaredClass("com.android.camera.ui.CommonFunctionTip")
                    .name("setActive").paramTypes(boolean.class).returnType(void.class))
                .addCaller(MethodMatcher.create().declaredClass("com.android.camera.ui.PictureStyleView")
                    .name("onDraw").paramTypes(Canvas.class).returnType(void.class))
            )).singleOrNull());
        if (mTintGetter != null) return true;

        mCameraColorGetterMethod = requiredMember("CameraColorGetter", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                MethodData methodData = bridge.findMethod(FindMethod.create()
                        .matcher(MethodMatcher.create()
                                .addCaller(MethodMatcher.create().declaredClass("com.android.camera.fragment.FragmentMasterFilter"))
                                .addCaller(MethodMatcher.create().declaredClass("com.android.camera.customization.BGTintTextView"))
                                .addCaller(MethodMatcher.create().declaredClass("com.android.camera.fragment.FragmentBottomPopupTips"))
                                .addCaller(MethodMatcher.create().declaredClass("com.android.camera.fragment.aiwatermark.holder.WatermarkHolder"))
                                .addCaller(MethodMatcher.create().declaredClass("com.android.camera2.compat.theme.common.MiThemeOperationBottom"))
                                .modifiers(Modifier.STATIC)
                                .returnType(int.class)
                                .paramCount(0)
                        )).singleOrNull();
                return methodData;
            }
        });
        mCameraColorField = requiredMember("CameraColor", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                FieldData fieldData = bridge.findField(FindField.create()
                        .matcher(FieldMatcher.create()
                                .declaredClass(mCameraColorGetterMethod.getDeclaringClass())
                                .type(int.class)
                        )).singleOrNull();
                return fieldData;
            }
        });
        return true;
    }

    @Override
    public void init() {
        int color = PrefsBridge.getInt("camera_custom_theme_color_picker", -2025677);
        if (mTintGetter != null) {
            hookMethod(mTintGetter, new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    if (!param.isSkipped() && !param.getHasThrowable() && param.getResult() instanceof Integer) {
                        param.setResult(color);
                    }
                }
            });
            return;
        }
        setStaticIntField(mCameraColorField.getDeclaringClass(), mCameraColorField.getName(), color);
    }
}
