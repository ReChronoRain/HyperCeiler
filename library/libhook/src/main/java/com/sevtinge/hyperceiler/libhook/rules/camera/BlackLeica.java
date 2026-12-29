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

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.dexkit.IDexKit;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.FindField;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.FieldMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.ClassData;
import org.luckypray.dexkit.result.FieldData;
import org.luckypray.dexkit.result.MethodData;
import org.luckypray.dexkit.result.base.BaseData;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class BlackLeica extends BaseHook {
    private Method mIsWhiteBackground;
    private Method mWatermarkType;
    private Class<?> mTextColorMakerClazz;
    private Method mWaterMakerLeicaMethod;
    private Class<?> mDescStringColorMakerClazz;
    private Method mTextPainterMethod;
    private Method mTextColorMakerMethod;
    private Field mDescStringColorField;
    private Field mLeicaPendantColorField;

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        // Camera 6.6/6.7 uses one flag for both the MIVI frame and the contrasting
        // version text. Its old WaterMakerLeica code only edits instant photos.
        mIsWhiteBackground = optionalMember("WhiteWatermarkBackgroundV1", bridge ->
            bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                .modifiers(Modifier.STATIC).paramCount(0).returnType(boolean.class)
                .usingEqStrings("pref_watermark_cv_background_color_key")
                .addCaller(MethodMatcher.create().name("initType").paramCount(0))
                .addCaller(MethodMatcher.create().name("initParams").paramCount(0)
                    .usingEqStrings("versionNumColor", "#FF000000", "#FFFFFFFF"))
            )).singleOrNull());
        if (mIsWhiteBackground != null) {
            mWatermarkType = optionalMember("WatermarkTypeV1", bridge ->
                bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .declaredClass(mIsWhiteBackground.getDeclaringClass())
                    .modifiers(Modifier.STATIC).paramCount(0).returnType(String.class)
                    .usingEqStrings("pref_camera_watermark_type_key", "watermark_off")
                )).singleOrNull());
            if (mWatermarkType != null) return true;
        }

        mTextColorMakerClazz = requiredMember("TextColorMakerClazz", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                ClassData clazzData = bridge.findClass(FindClass.create()
                        .matcher(ClassMatcher.create()
                                .usingStrings("get(ColorSpace.Named.SRGB)", "bitmap")
                        )).singleOrNull();
                return clazzData;
            }
        });

        mWaterMakerLeicaMethod = optionalMember("WaterMakerLeicaNew", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                MethodData methodData = bridge.findMethod(FindMethod.create()
                    .matcher(MethodMatcher.create()
                        .usingStrings("deviceNameLengthType")
                        .returnType(mTextColorMakerClazz)
                    )).singleOrNull();
                return methodData;
            }
        });
        if (mWaterMakerLeicaMethod == null) {
            mWaterMakerLeicaMethod = requiredMember("WaterMakerLeica", new IDexKit() {
                @Override
                public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                    MethodData methodData = bridge.findMethod(FindMethod.create()
                        .matcher(MethodMatcher.create()
                            .paramTypes(int.class, int.class, float.class, String.class, String.class, String.class, boolean.class, String.class, boolean.class, Drawable.class)
                        )).singleOrNull();
                    return methodData;
                }
            });
        }

        mDescStringColorMakerClazz = optionalMember("DescStringColorMakerClazzNew", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                ClassData clazzData = bridge.findClass(FindClass.create()
                    .matcher(ClassMatcher.create()
                        .addMethod(MethodMatcher.create()
                            .usingStrings("deviceNameLengthType")
                            .returnType(mTextColorMakerClazz)
                        )
                    )).singleOrNull();
                return clazzData;
            }
        });
        if (mDescStringColorMakerClazz == null) {
            mDescStringColorMakerClazz = requiredMember("DescStringColorMakerClazz", new IDexKit() {
                @Override
                public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                    ClassData clazzData = bridge.findClass(FindClass.create()
                        .matcher(ClassMatcher.create()
                            .addMethod(MethodMatcher.create()
                                .paramTypes(int.class, int.class, float.class, String.class, String.class, String.class, boolean.class, String.class, boolean.class, Drawable.class)
                            )
                        )).singleOrNull();
                    return clazzData;
                }
            });
        }

        // Class<?> clazz1 = method1.getClass();
        mTextPainterMethod = requiredMember("TextPainter", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                MethodData methodData = bridge.findMethod(FindMethod.create()
                        .matcher(MethodMatcher.create()
                                .paramTypes(Typeface.class, float.class, int.class)
                                .returnType(TextPaint.class)
                        )).singleOrNull();
                return methodData;
            }
        });
        mTextColorMakerMethod = requiredMember("TextColorMaker", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                MethodData methodData = bridge.findMethod(FindMethod.create()
                        .matcher(MethodMatcher.create()
                                .declaredClass(mTextColorMakerClazz)
                                .paramTypes(int.class)
                                .returnType(mTextColorMakerClazz)
                        )).singleOrNull();
                return methodData;
            }
        });
        mDescStringColorField = requiredMember("DescStringColor", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                FieldData fieldData = bridge.findField(FindField.create()
                        .matcher(FieldMatcher.create()
                                .declaredClass(mDescStringColorMakerClazz)
                                .type(int.class)
                                .addReadMethod(MethodMatcher.create().name(mWaterMakerLeicaMethod.getName()))
                        )).singleOrNull();
                return fieldData;
            }
        });
        mLeicaPendantColorField = requiredMember("LeicaPendantColor", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                FieldData fieldData = bridge.findField(FindField.create()
                        .matcher(FieldMatcher.create()
                                .declaredClass(ClassMatcher.create()
                                        .usingStrings("#33000000", "ISWN")
                                )
                                .type(int.class)
                        )).singleOrNull();
                return fieldData;
            }
        });
        return true;
    }

    @Override
    public void init() {
        if (mIsWhiteBackground != null && mWatermarkType != null) {
            hookMethod(mIsWhiteBackground, new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    if (param.isSkipped() || param.getHasThrowable() || !Boolean.TRUE.equals(param.getResult())) return;
                    // Film uses the same getter. Read the current mode on each call
                    // and leave the camera's saved preference untouched.
                    try {
                        if ("watermark_leica".equals(mWatermarkType.invoke(null))) {
                            param.setResult(false);
                        }
                    } catch (ReflectiveOperationException | RuntimeException e) {
                        debugCallbackError("Read camera watermark type", e);
                    }
                }
            });
            return;
        }
        com.sevtinge.hyperceiler.libhook.base.BaseHook.setStaticIntField(mDescStringColorField.getDeclaringClass(), mDescStringColorField.getName(), Color.parseColor("#8CFFFFFF"));
        com.sevtinge.hyperceiler.libhook.base.BaseHook.setStaticIntField(mLeicaPendantColorField.getDeclaringClass(), mLeicaPendantColorField.getName(), Color.parseColor("#33FFFFFF"));
        hookMethod(mWaterMakerLeicaMethod, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                hookMethod(mTextPainterMethod, new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        if ((int) param.getArgs()[2] == -16777216) param.getArgs()[2] = -1;
                    }
                });
                hookMethod(mTextColorMakerMethod, new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        param.getArgs()[0] = 1048576;
                    }
                });
            }
        });
    }
}
