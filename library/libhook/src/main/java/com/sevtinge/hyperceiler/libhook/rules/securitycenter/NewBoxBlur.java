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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.blur.BlurUtils;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

import java.lang.reflect.Method;

/** Applies custom background blur to SecurityCenter Game/Video toolbox views. */
public class NewBoxBlur extends BaseHook {
    private static final String PREF_BG_CUSTOM = "security_center_newbox_bg_custom";
    private static final String TURBO_LAYOUT = "com.miui.gamebooster.windowmanager.newbox.TurboLayout";
    private static final String TOP_VIEW = "com.miui.gamebooster.windowmanager.newbox.NewToolBoxTopView";
    private static final String LEGACY_DOCK_LAYOUT = "com.miui.gamebooster.windowmanager.newbox.j";
    private static final String LEGACY_VIDEO_BOX = "com.miui.gamebooster.videobox.adapter.i";
    private static final String LEGACY_METHOD_A = "a";

    Class<?> mTurboaLayout;
    Class<?> mVideoBoxCls;
    Class<?> mTurboLayout;
    Class<?> mDockLayout;

    @Override
    public void init() {
        mTurboLayout = findClassIfExists(TURBO_LAYOUT);
        mTurboaLayout = findClassIfExists(TOP_VIEW);
        mDockLayout = resolveReturnType(mTurboLayout, "getDockLayout", LEGACY_DOCK_LAYOUT);
        mVideoBoxCls = resolveReturnType(mTurboLayout, "getVideoBoxViewAdapter", LEGACY_VIDEO_BOX);

        hookDockLayout();
        hookTurboLayout();
        hookTopView();
        hookVideoBox();
    }

    private Class<?> resolveReturnType(Class<?> owner, String methodName, String fallback) {
        if (owner != null) {
            try {
                Method getter = owner.getMethod(methodName);
                Class<?> ret = getter.getReturnType();
                if (ret != void.class && ret != Object.class) {
                    return ret;
                }
            } catch (NoSuchMethodException ignored) {
                // Fall back to legacy obfuscated class name.
            }
        }
        return findClassIfExists(fallback);
    }

    private void hookDockLayout() {
        if (mDockLayout == null || !ViewGroup.class.isAssignableFrom(mDockLayout)) {
            return;
        }
        hookAllConstructors(mDockLayout, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                ViewGroup view = (ViewGroup) param.getThisObject();
                int paddingVertical = DisplayUtils.dp2px(PrefsBridge.getInt("security_center_newbox_bg_padding_vertical", 10));
                int paddingHorizontal = DisplayUtils.dp2px(PrefsBridge.getInt("security_center_newbox_bg_padding_horizontal", 10));
                view.setPadding(paddingHorizontal, paddingVertical, paddingHorizontal, paddingVertical);
                new BlurUtils(view, PREF_BG_CUSTOM);
            }
        });
    }

    private void hookTurboLayout() {
        if (mTurboLayout == null) {
            return;
        }
        hookAllConstructors(mTurboLayout, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Object dock = callMethod(param.getThisObject(), "getDockLayout");
                if (dock instanceof ViewGroup view) {
                    new BlurUtils(view, PREF_BG_CUSTOM);
                }
            }
        });
    }

    private void hookTopView() {
        if (mTurboaLayout == null) {
            return;
        }
        Method toggleMethod = findTopViewToggleMethod(mTurboaLayout);
        if (toggleMethod != null) {
            hookMethod(toggleMethod, new IMethodHook() {
                @Override
                public void after(HookParam param) {
                    Object raw = getObjectField(param.getThisObject(), "j");
                    if (raw instanceof ImageView view) {
                        GradientDrawable shapeDrawable = new GradientDrawable();
                        shapeDrawable.setColor(Color.TRANSPARENT);
                        view.setImageDrawable(shapeDrawable);
                    }
                }
            });
        }
        findAndHookMethod(mTurboaLayout, "onAttachedToWindow", new IMethodHook() {
            @Override
            public void after(HookParam param) {
                View view = (View) param.getThisObject();
                new BlurUtils(view, PREF_BG_CUSTOM);
            }
        });
    }

    private Method findTopViewToggleMethod(Class<?> owner) {
        try {
            return owner.getDeclaredMethod(LEGACY_METHOD_A, boolean.class, boolean.class);
        } catch (NoSuchMethodException ignored) {
            for (Method method : owner.getDeclaredMethods()) {
                Class<?>[] params = method.getParameterTypes();
                if (params.length != 2 || method.getReturnType() != void.class) {
                    continue;
                }
                if (params[0] == boolean.class && params[1] == boolean.class) {
                    return method;
                }
            }
            return null;
        }
    }

    private void hookVideoBox() {
        if (mVideoBoxCls == null) {
            return;
        }
        Method legacyMethod = findDeclared(mVideoBoxCls, LEGACY_METHOD_A, Context.class, boolean.class);
        if (legacyMethod != null) {
            hookMethod(legacyMethod, createVideoBoxHook("b"));
            return;
        }
        Method os4Method = findDeclared(mVideoBoxCls, "k", Context.class, boolean.class, boolean.class);
        if (os4Method != null) {
            hookMethod(os4Method, createVideoBoxHook(LEGACY_METHOD_A));
        }
    }

    private Method findDeclared(Class<?> owner, String name, Class<?>... params) {
        try {
            return owner.getDeclaredMethod(name, params);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private IMethodHook createVideoBoxHook(String fieldName) {
        return new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Object target = param.getResult();
                if (!(target instanceof ViewGroup)) {
                    target = getObjectField(param.getThisObject(), fieldName);
                }
                if (target instanceof ViewGroup viewGroup) {
                    new BlurUtils(viewGroup, PREF_BG_CUSTOM);
                }
            }
        };
    }
}
