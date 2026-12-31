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

package com.sevtinge.hyperceiler.libhook.rules.community;

import android.os.Build;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

import java.lang.reflect.Method;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class DeviceModify extends BaseHook {
    private String device;
    private String model;
    private String manufacturer;
    private Method propertyGetter;
    private Method deviceGetter;
    private Method modelGetter;
    private Method manufacturerGetter;

    private static String configured(String key) {
        String value = PrefsBridge.getString(key, "");
        if (value == null) return null;
        String text = value.strip();
        return text.isEmpty() ? null : text;
    }

    @Override
    protected boolean useDexKit() {
        // 主开关由社区入口检查。三个字段都留空时，无需扫描或注册回调。
        device = configured("community_device_modify_device");
        model = configured("community_device_modify_model");
        manufacturer = configured("community_device_modify_manufacturer");
        return device != null || model != null || manufacturer != null;
    }

    @Override
    protected boolean initDexKit() {
        // 社区版本之间的内部读法不同。任意方法缺失或匹配不唯一时，只略过该方法。
        propertyGetter = optionalMember("SystemPropertiesGetStringWithNull", bridge ->
            bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                .declaredClass("com.xiaomi.vipbase.utils.SystemProperties")
                .paramCount(1)
                .returnType(String.class))).singleOrNull());
        if (device != null) {
            deviceGetter = optionalMember("GetDevice", bridge ->
                bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .usingStrings("ro.product.mod_device")
                    .returnType(String.class)
                    .paramCount(0))).singleOrNull());
        }
        if (model != null) {
            modelGetter = optionalMember("GetModel", bridge ->
                bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .usingStrings("ro.product.model"))).singleOrNull());
        }
        if (manufacturer != null) {
            manufacturerGetter = optionalMember("GetManufacturer", bridge ->
                bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .usingStrings("ro.product.manufacturer"))).singleOrNull());
        }
        return true;
    }

    @Override
    public void init() {
        applyField("DEVICE", device, deviceGetter);
        applyField("MODEL", model, modelGetter);
        applyField("MANUFACTURER", manufacturer, manufacturerGetter);

        if (propertyGetter == null) return;
        hookMethod(propertyGetter, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                // 属性名可能在运行时拼接。未填写的字段继续使用各自原值。
                Object key = param.getArgs()[0];
                String value;
                if ("ro.product.model".equals(key)) {
                    value = model;
                } else if ("ro.product.device".equals(key) || "ro.product.mod_device".equals(key)) {
                    value = device;
                } else if ("ro.product.manufacturer".equals(key)) {
                    value = manufacturer;
                } else {
                    return;
                }
                if (value != null) param.setResult(value);
            }
        });
    }

    private void applyField(String field, String value, Method getter) {
        if (value == null) return;
        setStaticObjectField(Build.class, field, value);
        if (getter != null && getter.getReturnType() == String.class) {
            hookMethod(getter, returnConstant(value));
        }
    }
}
