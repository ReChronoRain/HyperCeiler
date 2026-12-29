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
package com.sevtinge.hyperceiler.libhook.rules.various.system;

import android.view.View;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class MiuiAppNoOverScroll extends BaseHook {

    @Override
    public void init() {
        install("miuix.springback.view.SpringBackLayout", "setSpringBackEnable", false);
        install("androidx.recyclerview.widget.RemixRecyclerView", "setSpringEnabled", true);
    }

    private void install(String name, String setter, boolean recycler) {
        Class<?> type = findClassIfExists(name);
        if (type == null || !View.class.isAssignableFrom(type)) return;

        // 新版列表和外层回弹容器分别保存开关，旧版列表沿用容器的字段名。
        Field state = recycler ? findFlag(type, "mSpringEnabled") : null;
        final Field flag = state != null ? state : findFlag(type, "mSpringBackEnable");
        if (recycler || flag != null) {
            try {
                hookAllConstructors(type, new IMethodHook() {
                    @Override
                    public void after(HookParam param) {
                        Object target = param.getThisObject();
                        if (recycler && target instanceof View view) {
                            view.setOverScrollMode(View.OVER_SCROLL_NEVER);
                        }
                        disableSpringBack(target, flag);
                    }
                });
            } catch (RuntimeException | LinkageError e) {
                XposedLog.e(TAG, name + " constructor", e);
            }
        }

        // 构造时写入失败时，仍独立拦截后续设置。
        hookSpringSetter(type, setter, flag);
    }

    private void hookSpringSetter(Class<?> type, String setter, Field flag) {
        try {
            Method method = type.getDeclaredMethod(setter, boolean.class);
            if (method.getReturnType() != void.class || Modifier.isStatic(method.getModifiers())
                || Modifier.isAbstract(method.getModifiers())) return;
            hookMethod(method, new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    // 字段改名时仍可通过原有方法关闭回弹。
                    param.getArgs()[0] = false;
                    disableSpringBack(param.getThisObject(), flag);
                }
            });
        } catch (NoSuchMethodException ignored) {
            // 部分版本只有构造时写入的标志位。
        } catch (RuntimeException | LinkageError e) {
            XposedLog.e(TAG, type.getName() + "." + setter, e);
        }
    }

    private static Field findFlag(Class<?> type, String name) {
        for (Class<?> c = type; c != null && c != View.class; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField(name);
                int flags = field.getModifiers();
                if (field.getType() != boolean.class || Modifier.isStatic(flags) || Modifier.isFinal(flags)) {
                    return null;
                }
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                // 继续检查父类中的兼容字段。
            } catch (RuntimeException | LinkageError ignored) {
                return null;
            }
        }
        return null;
    }

    private static void disableSpringBack(Object target, Field flag) {
        if (flag == null || !flag.getDeclaringClass().isInstance(target)) return;
        try {
            flag.setBoolean(target, false);
        } catch (IllegalAccessException ignored) {
            // 字段不可写时，方法参数和系统越界模式仍可独立生效。
        }
    }
}
