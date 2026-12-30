/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.libhook.rules.camera;

import android.os.Bundle;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** 相机首次读取实验室属性后，使用缓存值构建设置标签。 */
final class LabOptionsTarget {
    final Method property;
    final Method buildTabs;
    final Field labFlag;

    private LabOptionsTarget(Method property, Method buildTabs, Field labFlag) {
        this.property = property;
        this.buildTabs = buildTabs;
        this.labFlag = labFlag;
    }

    static LabOptionsTarget resolve(int version, ClassLoader loader) {
        try {
            // 只解析当前版本对应的固定类，延迟初始化以保留首次属性读取的时机。
            return switch (version) {
                case 670006204 -> match(loader, Class.forName("Vr.g", false, loader),
                    Class.forName("Va.d", false, loader), "A", "As");
                case 660005705 -> match(loader, Class.forName("ur.g", false, loader),
                    Class.forName("Qa.b", false, loader), "z", "yq");
                default -> null;
            };
        } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
            return null;
        }
    }

    private static LabOptionsTarget match(ClassLoader loader, Class<?> props, Class<?> cache,
                                           String field, String builder) throws ReflectiveOperationException {
        Class<?> ui = Class.forName("com.android.camera.CameraPreferenceActivity", false, loader);
        Method property = props.getDeclaredMethod("c", String.class, boolean.class);
        Method buildTabs = ui.getDeclaredMethod(builder, Bundle.class);
        Field flag = cache.getDeclaredField(field);
        int mask = Modifier.PUBLIC | Modifier.STATIC | Modifier.FINAL;
        if (!Modifier.isStatic(property.getModifiers()) || property.getReturnType() != boolean.class
            || Modifier.isStatic(buildTabs.getModifiers()) || buildTabs.getReturnType() != void.class
            || flag.getType() != boolean.class || (flag.getModifiers() & mask) != mask) return null;
        return new LabOptionsTarget(property, buildTabs, flag);
    }
}
