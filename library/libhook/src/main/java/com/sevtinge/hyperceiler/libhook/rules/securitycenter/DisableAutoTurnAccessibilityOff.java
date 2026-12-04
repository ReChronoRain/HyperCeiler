package com.sevtinge.hyperceiler.libhook.rules.securitycenter;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.dexkit.IDexKit;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.base.BaseData;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class DisableAutoTurnAccessibilityOff extends BaseHook {
    private Method mRemoveAccessibilityMethod;

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        // 新版安全服务移除了 "try to remove: " 日志字符串，优先按写入 enabled_accessibility_services 的方法特征匹配
        mRemoveAccessibilityMethod = optionalMember("RemoveAccessibilityNew", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                return bridge.findMethod(FindMethod.create()
                    .matcher(MethodMatcher.create()
                        .returnType(List.class)
                        .paramTypes(List.class)
                        .usingStrings("enabled_accessibility_services", ":")
                        .addInvoke("Landroid/provider/Settings$Secure;->putString(Landroid/content/ContentResolver;Ljava/lang/String;Ljava/lang/String;)Z")
                    )).singleOrNull();
            }
        });
        if (mRemoveAccessibilityMethod == null) {
            mRemoveAccessibilityMethod = optionalMember("RemoveAccessibility", new IDexKit() {
                @Override
                public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                    return bridge.findMethod(FindMethod.create()
                        .matcher(MethodMatcher.create()
                            .usingStrings("try to remove: ")
                        )).singleOrNull();
                }
            });
        }
        return mRemoveAccessibilityMethod != null;
    }

    @Override
    public void init() {
        if (mRemoveAccessibilityMethod == null) {
            return;
        }
        final boolean returnsList = List.class.isAssignableFrom(mRemoveAccessibilityMethod.getReturnType());
        hookMethod(mRemoveAccessibilityMethod, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                param.setResult(returnsList ? new ArrayList<>() : null);
            }
        });
    }
}
