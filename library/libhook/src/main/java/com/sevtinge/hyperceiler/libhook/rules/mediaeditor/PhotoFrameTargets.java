/* SPDX-License-Identifier: AGPL-3.0-or-later */
package com.sevtinge.hyperceiler.libhook.rules.mediaeditor;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;

/** 相册编辑器 2.10.43.3.4 的画框分类判断。混淆名仅适用于这个版本，签名不符时交给原有规则。 */
final class PhotoFrameTargets {
    static final int VERSION = 210994334;

    final Method leica;
    final Method poco;
    final Method redmi;
    final List<Method> common;

    private PhotoFrameTargets(Class<?> owner, Class<?> photo) throws ReflectiveOperationException {
        leica = predicate(owner, "b");
        poco = predicate(owner, "c");
        redmi = predicate(owner, "e");
        // 经典菜单也会同时检查 i()、b() 和 e()。保留原生 i()，避免误当作徕卡开关。
        predicate(owner, "i");
        common = List.of(predicate(owner, "a", photo), predicate(owner, "d", photo),
            predicate(owner, "f", photo), predicate(owner, "j", photo));
    }

    static PhotoFrameTargets resolve(int version, ClassLoader loader) {
        if (version != VERSION) return null;
        try {
            Class<?> owner = Class.forName("pt.a", false, loader);
            Class<?> photo = Class.forName("qc.b", false, loader);
            return new PhotoFrameTargets(owner, photo);
        } catch (ReflectiveOperationException | SecurityException | LinkageError unavailable) {
            return null;
        }
    }

    private static Method predicate(Class<?> owner, String name, Class<?>... parameters)
            throws ReflectiveOperationException {
        Method method = owner.getDeclaredMethod(name, parameters);
        if (!Modifier.isStatic(method.getModifiers()) || method.getReturnType() != boolean.class) {
            throw new NoSuchMethodException(name);
        }
        return method;
    }
}
