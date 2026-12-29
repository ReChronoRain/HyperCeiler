package com.sevtinge.hyperceiler.libhook.rules.voiceassist;

import android.content.Context;
import android.content.res.Resources;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.api.ContextUtils;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;
import com.sevtinge.hyperceiler.libhook.utils.hookapi.dexkit.IDexKit;

import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindClass;
import org.luckypray.dexkit.query.matchers.ClassMatcher;
import org.luckypray.dexkit.result.ClassData;
import org.luckypray.dexkit.result.base.BaseData;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

import java.lang.reflect.Constructor;
import java.util.Arrays;

public class RemoveScreenTransWatermark extends BaseHook {

    private Class<?> mClazz;

    @Override
    protected boolean useDexKit() {
        return true;
    }

    @Override
    protected boolean initDexKit() {
        mClazz = optionalMember("ProcessScreenTransResultClazz", new IDexKit() {
            @Override
            public BaseData dexkit(DexKitBridge bridge) throws ReflectiveOperationException {
                ClassData clazzData = bridge.findClass(FindClass.create()
                    .matcher(ClassMatcher.create()
                        .usingStrings("TextConfig(text=")
                    )).singleOrNull();
                return clazzData;
            }
        });
        return true;
    }

    @Override
    public void init() {
        Constructor<?> primary = primaryConstructor(mClazz);
        if (primary == null) return;

        // 两个绘制入口都由默认参数构造器转调主构造器。只在最终赋值处处理一次。
        Class<?>[] types = primary.getParameterTypes();
        Object[] args = Arrays.copyOf(types, types.length + 1, Object[].class);
        args[types.length] = new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object[] values = param.getArgs();
                if (values.length == 0 || !(values[0] instanceof String text) || text.isBlank()) return;
                if (matchesWatermark(text)) values[0] = " ";
            }
        };
        findAndHookConstructor(mClazz, args);
    }

    static Constructor<?> primaryConstructor(Class<?> type) {
        if (type == null) return null;
        Constructor<?> selected = null;
        for (Constructor<?> candidate : type.getDeclaredConstructors()) {
            if (candidate.isSynthetic() || candidate.getParameterCount() == 0
                || candidate.getParameterTypes()[0] != String.class) continue;
            // 版本变化时不能靠构造器顺序猜测用途，以免把其他文字一同清空。
            if (selected != null) return null;
            selected = candidate;
        }
        return selected;
    }

    private record Watermark(Resources resources, int id) {}
    private volatile Watermark watermark;

    private boolean matchesWatermark(String text) {
        // 按宿主资源名匹配。只缓存资源与编号，语言变化后仍取当前配置的文字。
        Watermark mark = watermark;
        try {
            if (mark == null) {
                Context app = ContextUtils.getContextNoError(ContextUtils.FLAG_CURRENT_APP);
                if (app == null || !"com.miui.voiceassist".equals(app.getPackageName())) return false;
                Resources res = app.getResources();
                int id = res.getIdentifier("screen_translation_watermark_tips", "string", app.getPackageName());
                if (id == 0) return false;
                mark = new Watermark(res, id);
                watermark = mark;
            }
            return text.equals(mark.resources().getString(mark.id()));
        } catch (Resources.NotFoundException ignored) {
            return false;
        }
    }
}
