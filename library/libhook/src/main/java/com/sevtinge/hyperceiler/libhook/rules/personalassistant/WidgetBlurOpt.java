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

package com.sevtinge.hyperceiler.libhook.rules.personalassistant;

import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Point;
import android.view.View;

import com.sevtinge.hyperceiler.libhook.R;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.dexkit.IDexKit;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.enums.StringMatchType;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;
import org.luckypray.dexkit.result.base.BaseData;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class WidgetBlurOpt extends BaseHook {
    private static final int BLEND_MODE_LINEAR_LIGHT = 100;
    private static final int BLEND_MODE_LAB = 106;
    private static final int BLEND_MODE_SRC_OVER = 3;

    private static final class CachedColors {
        final int nightMode;
        final int linearLight;
        final int lab;
        final int srcOver;

        CachedColors(int nightMode, int linearLight, int lab, int srcOver) {
            this.nightMode = nightMode;
            this.linearLight = linearLight;
            this.lab = lab;
            this.srcOver = srcOver;
        }
    }

    private Method mSetMiBackgroundBlendColorsMethod;
    private volatile CachedColors mCachedColors;

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        mSetMiBackgroundBlendColorsMethod = optionalMember("SetMiBackgroundBlendColors", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                MethodData methodData = bridge.findMethod(FindMethod.create()
                        .matcher(MethodMatcher.create()
                                .declaredClass(ClassMatcher.create()
                                        .className("com.miui.personalassistant.", StringMatchType.StartsWith))
                                .usingStrings("setMiBackgroundBlendColors")
                                .paramTypes(View.class, ArrayList.class)
                        )).singleOrNull();
                return methodData;
            }
        });
        return true;
    }

    @Override
    public void init() {
        if (mSetMiBackgroundBlendColorsMethod == null) {
            return;
        }
        hookMethod(mSetMiBackgroundBlendColorsMethod, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object[] args = param.getArgs();
                if (args == null || args.length < 2) return;
                if (!(args[0] instanceof View view) || !(args[1] instanceof List<?> list)) return;
                if (list.size() != 3) return;
                if (!(list.get(0) instanceof Point p0)
                        || !(list.get(1) instanceof Point p1)
                        || !(list.get(2) instanceof Point p2)) {
                    return;
                }
                if (p0.y != BLEND_MODE_LINEAR_LIGHT || p1.y != BLEND_MODE_LAB || p2.y != BLEND_MODE_SRC_OVER) {
                    return;
                }
                Context context = view.getContext();
                if (context == null) return;
                CachedColors colors = resolveColors(context);
                if (colors == null) return;
                p0.x = colors.linearLight;
                p1.x = colors.lab;
                p2.x = colors.srcOver;
            }
        });
    }

    private CachedColors resolveColors(Context context) {
        Resources res = context.getResources();
        if (res == null) return null;
        int nightMode = res.getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        CachedColors cached = mCachedColors;
        if (cached != null && cached.nightMode == nightMode) {
            return cached;
        }
        CachedColors resolved;
        try {
            Resources modRes = AppsTool.getModuleRes(context);
            if (modRes == null) return null;
            resolved = new CachedColors(
                    nightMode,
                    modRes.getColor(R.color.pa_widget_blur_color_linear_light, null),
                    modRes.getColor(R.color.pa_widget_blur_color_lab, null),
                    modRes.getColor(R.color.pa_widget_blur_color_src_over, null)
            );
        } catch (Resources.NotFoundException ignored) {
            // 模块颜色暂不可用时保留宿主配色，下一次绘制再尝试读取。
            return null;
        }
        mCachedColors = resolved;
        return resolved;
    }
}