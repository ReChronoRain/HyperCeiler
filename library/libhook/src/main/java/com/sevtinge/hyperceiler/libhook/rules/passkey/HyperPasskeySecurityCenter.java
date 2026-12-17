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

import android.content.Context;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.ClassData;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Source:
 * https://github.com/Howard20181/HyperPasskey
 * (PasskeyHook.java: securityCenterHook)
 *
 * <p>Security Center part of HyperPasskey: stop it from writing its own
 * autofill / credential service defaults into Settings.Secure, which would
 * override the provider the user picked.
 */
public class HyperPasskeySecurityCenter extends BaseHook {
    private static final Map<Class<?>, String> PRIMITIVE_DESCRIPTORS = Map.of(
        boolean.class, "Z",
        byte.class, "B",
        char.class, "C",
        short.class, "S",
        int.class, "I",
        long.class, "J",
        float.class, "F",
        double.class, "D",
        void.class, "V"
    );

    private Method setStringResourceConfigIfNeed;
    private Method configForAutofillService;
    private Method setStringArrayResourceConfigIfNeed;
    private Method setDefaultConfigForAutofillAndCredentialManager;

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        setStringResourceConfigIfNeed = optionalMember("setStringResourceConfigIfNeed", bridge ->
            bridge.findMethod(FindMethod.create()
                .searchInClass(securityCenterClasses(bridge))
                .matcher(MethodMatcher.create()
                    .anyOf(
                        MethodMatcher.create()
                            .paramTypes(Context.class, String.class, int.class),
                        MethodMatcher.create()
                            .paramTypes(String.class, int.class))
                    .addInvoke("Landroid/content/res/Resources;->getString(I)Ljava/lang/String;")
                    .addInvoke("Landroid/provider/Settings$Secure;->putString(Landroid/content/ContentResolver;Ljava/lang/String;Ljava/lang/String;)Z")))
                .singleOrNull());
        if (setStringResourceConfigIfNeed != null) {
            String invoke = descriptor(setStringResourceConfigIfNeed);
            configForAutofillService = optionalMember("configForAutofillService", bridge ->
                bridge.findMethod(FindMethod.create()
                    .searchInClass(securityCenterClasses(bridge))
                    .matcher(MethodMatcher.create()
                        .addEqString("autofill_service")
                        .addInvoke(invoke)))
                    .singleOrNull());
        }
        setStringArrayResourceConfigIfNeed = optionalMember("setStringArrayResourceConfigIfNeed", bridge ->
            bridge.findMethod(FindMethod.create()
                .searchInClass(securityCenterClasses(bridge))
                .matcher(MethodMatcher.create()
                    .anyOf(
                        MethodMatcher.create()
                            .paramTypes(Context.class, String.class, int.class),
                        MethodMatcher.create()
                            .paramTypes(String.class, int.class))
                    .addInvoke("Landroid/content/res/Resources;->getStringArray(I)[Ljava/lang/String;")
                    .addInvoke("Landroid/provider/Settings$Secure;->putString(Landroid/content/ContentResolver;Ljava/lang/String;Ljava/lang/String;)Z")))
                .singleOrNull());
        if (setStringArrayResourceConfigIfNeed != null) {
            String invoke = descriptor(setStringArrayResourceConfigIfNeed);
            setDefaultConfigForAutofillAndCredentialManager =
                optionalMember("setDefaultConfigForAutofillAndCredentialManager", bridge ->
                    bridge.findMethod(FindMethod.create()
                        .searchInClass(securityCenterClasses(bridge))
                        .matcher(MethodMatcher.create()
                            .usingEqStrings("credential_service", "credential_service_primary")
                            .addInvoke(invoke)))
                        .singleOrNull());
        }
        return true;
    }

    @Override
    public void init() {
        if (setStringResourceConfigIfNeed != null) {
            deoptimize(setStringResourceConfigIfNeed);
        }
        if (configForAutofillService != null) {
            chain(configForAutofillService, chain -> null);
        }
        if (setStringArrayResourceConfigIfNeed != null) {
            deoptimize(setStringArrayResourceConfigIfNeed);
        }
        if (setDefaultConfigForAutofillAndCredentialManager != null) {
            chain(setDefaultConfigForAutofillAndCredentialManager, chain -> null);
        }
    }

    private static List<ClassData> securityCenterClasses(DexKitBridge bridge) {
        List<ClassData> classes = new ArrayList<>();
        ClassData application = bridge.getClassData("com.miui.securitycenter.Application");
        if (application != null) classes.add(application);
        ClassData cacheService = bridge.getClassData("com.miui.securitycenter.service.CacheService");
        if (cacheService != null) classes.add(cacheService);
        return classes;
    }

    /** Dex descriptor of a resolved method, for use as an addInvoke matcher. */
    private static String descriptor(Method method) {
        StringBuilder sb = new StringBuilder();
        sb.append('L').append(method.getDeclaringClass().getName().replace('.', '/')).append(';');
        sb.append("->").append(method.getName()).append('(');
        for (Class<?> param : method.getParameterTypes()) {
            sb.append(typeDescriptor(param));
        }
        sb.append(')').append(typeDescriptor(method.getReturnType()));
        return sb.toString();
    }

    private static String typeDescriptor(Class<?> type) {
        if (type.isArray()) {
            return "[" + typeDescriptor(type.getComponentType());
        }
        String primitive = PRIMITIVE_DESCRIPTORS.get(type);
        if (primitive != null) {
            return primitive;
        }
        return "L" + type.getName().replace('.', '/') + ";";
    }
}
