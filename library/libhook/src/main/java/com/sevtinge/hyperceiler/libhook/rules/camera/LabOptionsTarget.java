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
            return switch (version) {
                case 670006204 -> match(loader, "Vr.g", "Va.d", "A", "As");
                case 660005705 -> match(loader, "ur.g", "Qa.b", "z", "yq");
                default -> null;
            };
        } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
            return null;
        }
    }

    private static LabOptionsTarget match(ClassLoader loader, String reader, String flags,
                                           String field, String builder) throws ReflectiveOperationException {
        // 定位属性读取方法时避免提前初始化缓存。
        Class<?> props = Class.forName(reader, false, loader);
        Class<?> cache = Class.forName(flags, false, loader);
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
