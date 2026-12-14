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
package com.sevtinge.hyperceiler.libhook.rules.passkey;

import android.graphics.Point;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import android.os.Build;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Source:
 * https://github.com/Howard20181/HyperPasskey
 * (UnsafeUtils.kt)
 *
 * <p>Ported from Howard's UnsafeUtils. Android 17 (and 16 previews) reject
 * reflective writes to static final fields, so those writes go through
 * sun.misc.Unsafe instead. Unsafe is reached reflectively, matching how
 * other HyperCeiler rules access it, since this project has no stub for it.
 */
final class PasskeyFieldUtils {
    private static final boolean HAS_STATIC_FINAL_RESTRICTION =
        Build.VERSION.SDK_INT >= 37
            || (Build.VERSION.SDK_INT == 36 && Build.VERSION.PREVIEW_SDK_INT > 0);

    private static Object unsafe;
    private static Method getIntMethod;
    private static Method putBooleanMethod;
    private static Method putObjectMethod;
    private static Method putObjectVolatileMethod;
    private static Method getIntVolatileMethod;
    private static Method compareAndSwapIntMethod;
    private static Method objectFieldOffsetMethod;
    private static long fieldOffsetValue = -1;

    private PasskeyFieldUtils() {
    }

    // Fields handed in here come from BaseHook.findField and are already
    // accessible; re-resolving keeps that guarantee for any other caller
    // without open-coding visibility changes at every use site.
    private static Field accessible(Field field) {
        return BaseHook.findField(field.getDeclaringClass(), field.getName());
    }

    private static synchronized void ensureUnsafe() throws ReflectiveOperationException {
        if (unsafe != null) return;
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        unsafe = BaseHook.getStaticObjectField(unsafeClass, "theUnsafe");
        getIntMethod = unsafeClass.getMethod("getInt", Object.class, long.class);
        putBooleanMethod = unsafeClass.getMethod("putBoolean", Object.class, long.class, boolean.class);
        putObjectMethod = unsafeClass.getMethod("putObject", Object.class, long.class, Object.class);
        putObjectVolatileMethod = unsafeClass.getMethod("putObjectVolatile", Object.class, long.class, Object.class);
        getIntVolatileMethod = unsafeClass.getMethod("getIntVolatile", Object.class, long.class);
        compareAndSwapIntMethod = unsafeClass.getMethod("compareAndSwapInt",
            Object.class, long.class, int.class, int.class);
        objectFieldOffsetMethod = unsafeClass.getMethod("objectFieldOffset", Field.class);
    }

    private static boolean hasStaticFinalRestriction(Field field) {
        int staticFinal = Modifier.STATIC | Modifier.FINAL;
        return HAS_STATIC_FINAL_RESTRICTION && (field.getModifiers() & staticFinal) == staticFinal;
    }

    static void setStaticBooleanField(Field field, boolean value) throws ReflectiveOperationException {
        if (hasStaticFinalRestriction(field)) {
            setStaticBoolean(field, value);
            return;
        }
        try {
            accessible(field).setBoolean(null, value);
        } catch (IllegalAccessException e) {
            setStaticBoolean(field, value);
        }
    }

    private static void setStaticBoolean(Field field, boolean value) throws ReflectiveOperationException {
        ensureUnsafe();
        try {
            // Resolve the target field before reading its internal ART offset.
            accessible(field).get(null);
        } catch (IllegalAccessException ignored) {
        }
        long offset = ((Integer) getIntMethod.invoke(unsafe, field, fieldOffsetOffset())).longValue();
        putBooleanMethod.invoke(unsafe, field.getDeclaringClass(), offset, value);
    }

    static void setBooleanField(Field field, Object obj, boolean value) throws ReflectiveOperationException {
        if (hasStaticFinalRestriction(field)) {
            setBoolean(field, obj, value);
            return;
        }
        try {
            accessible(field).setBoolean(obj, value);
        } catch (IllegalAccessException e) {
            setBoolean(field, obj, value);
        }
    }

    static void setObjectField(Field field, Object obj, Object value) throws ReflectiveOperationException {
        if (hasStaticFinalRestriction(field)) {
            setObject(field, obj, value);
            return;
        }
        try {
            accessible(field).set(obj, value);
        } catch (IllegalAccessException e) {
            setObject(field, obj, value);
        }
    }

    private static void setBoolean(Field field, Object obj, boolean value) throws ReflectiveOperationException {
        ensureUnsafe();
        try {
            // Resolve the target field before reading its internal ART offset.
            accessible(field).getBoolean(obj);
        } catch (IllegalAccessException ignored) {
        }
        int modifiers = field.getModifiers();
        boolean isVolatile = (modifiers & Modifier.VOLATILE) != 0;
        long offset = ((Integer) getIntMethod.invoke(unsafe, field, fieldOffsetOffset())).longValue();
        if ((modifiers & Modifier.STATIC) != 0) {
            putBooleanMethod.invoke(unsafe, field.getDeclaringClass(), offset, value);
        } else if (isVolatile) {
            putInt8Volatile(obj, offset, value ? 1 : 0);
        } else {
            putBooleanMethod.invoke(unsafe, obj, offset, value);
        }
    }

    private static void setObject(Field field, Object obj, Object value) throws ReflectiveOperationException {
        ensureUnsafe();
        try {
            // Resolve the target field before reading its internal ART offset.
            accessible(field).get(obj);
        } catch (IllegalAccessException ignored) {
        }
        int modifiers = field.getModifiers();
        boolean isVolatile = (modifiers & Modifier.VOLATILE) != 0;
        long offset = ((Integer) getIntMethod.invoke(unsafe, field, fieldOffsetOffset())).longValue();
        if ((modifiers & Modifier.STATIC) != 0) {
            putObjectMethod.invoke(unsafe, field.getDeclaringClass(), offset, value);
        } else if (isVolatile) {
            putObjectVolatileMethod.invoke(unsafe, obj, offset, value);
        } else {
            putObjectMethod.invoke(unsafe, obj, offset, value);
        }
    }

    private static void putInt8Volatile(Object base, long offset, int unsigned)
        throws ReflectiveOperationException {
        long alignedOffset = offset & ~3L;
        int oldValue;
        int newValue;
        do {
            oldValue = (Integer) getIntVolatileMethod.invoke(unsafe, base, alignedOffset);
            int bits = (int) (offset - alignedOffset) * 8;
            newValue = (oldValue & ~(0xFF << bits)) | (unsigned << bits);
        } while (!(Boolean) compareAndSwapIntMethod.invoke(
            unsafe, base, alignedOffset, oldValue, newValue));
    }

    private static synchronized long fieldOffsetOffset() throws ReflectiveOperationException {
        if (fieldOffsetValue != -1) return fieldOffsetValue;
        ensureUnsafe();
        NoSuchFieldException noSuchFieldException = null;
        try {
            Field offsetField = BaseHook.findField(Field.class, "offset");
            offsetField.getInt(offsetField);
            fieldOffsetValue = (Long) objectFieldOffsetMethod.invoke(unsafe, offsetField);
            return fieldOffsetValue;
        } catch (UnsupportedOperationException ignored) {
        } catch (RuntimeException e) {
            // BaseHook.findField reports a missing field unchecked.
            noSuchFieldException = new NoSuchFieldException("Field.offset");
            noSuchFieldException.initCause(e);
        } catch (IllegalAccessException ignored) {
        }

        Field probeField = Point.class.getDeclaredField("x");
        probeField.getInt(new Point());
        int fieldOffset = ((Long) objectFieldOffsetMethod.invoke(unsafe, probeField)).intValue();
        for (long offset = 8; offset < 256; offset += 4) {
            if ((Integer) getIntMethod.invoke(unsafe, probeField, offset) != fieldOffset) continue;

            int modifiedOffset = ~fieldOffset;
            // putInt(Object, long, int) is only needed for this probe.
            Method putIntMethod = unsafe.getClass().getMethod("putInt", Object.class, long.class, int.class);
            putIntMethod.invoke(unsafe, probeField, offset, modifiedOffset);
            int currentOffset = ((Long) objectFieldOffsetMethod.invoke(unsafe, probeField)).intValue();
            putIntMethod.invoke(unsafe, probeField, offset, fieldOffset);
            if (currentOffset == modifiedOffset) {
                fieldOffsetValue = offset;
                return fieldOffsetValue;
            }
        }
        throw noSuchFieldException != null ? noSuchFieldException : new NoSuchFieldException("Field.offset");
    }
}
