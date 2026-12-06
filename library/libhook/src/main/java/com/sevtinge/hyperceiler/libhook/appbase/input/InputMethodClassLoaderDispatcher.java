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

package com.sevtinge.hyperceiler.libhook.appbase.input;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.rules.various.clipboard.ClearClipboard;
import com.sevtinge.hyperceiler.libhook.rules.various.clipboard.ClipboardUnlock;
import com.sevtinge.hyperceiler.libhook.rules.various.clipboard.UnlockIme;
import com.sevtinge.hyperceiler.libhook.rules.various.input.MiAospIme;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class InputMethodClassLoaderDispatcher extends BaseHook {
    private static final String HOT_RELOAD_IME_CLASSLOADERS_KEY =
        "InputMethodClassLoaderDispatcher.classLoaders";
    private static final String[] PROBE_HOLDER_CLASSES = new String[]{
        "android.inputmethodservice.InputMethodModuleManager",
        "android.inputmethodservice.InputMethodServiceStubImpl",
        "android.inputmethodservice.InputMethodServiceInjector"
    };

    private final Map<ClassLoader, Set<String>> mCompletedLoadersByClassLoader =
        Collections.synchronizedMap(new WeakHashMap<>());

    @Override
    public void init() {
        List<InputMethodDexHelper.Loader> enabledLoaders = buildEnabledLoaders();
        if (enabledLoaders.isEmpty()) {
            return;
        }

        // 热重载或晚挂载场景下，MIUI 输入法插件 ClassLoader 已经加载完成且不会再次调用 loadDex，
        // 必须立刻对跨代保存或宿主静态字段中已存在的插件 ClassLoader 补派发所有启用的规则。
        dispatchExistingClassLoaders(enabledLoaders);

        try {
            Class<?> moduleManager = findClassIfExists(
                "android.inputmethodservice.InputMethodModuleManager", null);
            if (moduleManager == null) {
                return;
            }
            hookAllMethods(
                moduleManager,
                "loadDex",
                new IMethodHook() {
                    @Override
                    public void after(HookParam param) {
                        ClassLoader imeClassLoader = extractClassLoader(param);
                        if (imeClassLoader == null) {
                            return;
                        }
                        rememberClassLoader(imeClassLoader);
                        dispatchToClassLoader(imeClassLoader, enabledLoaders);
                    }
                }
            );
        } catch (Throwable t) {
            XposedLog.e(TAG, getPackageName(), "Failed to hook InputMethodModuleManager.loadDex", t);
        }
    }

    private ClassLoader extractClassLoader(HookParam param) {
        Object result = param.getResult();
        if (result instanceof ClassLoader loader) {
            return loader;
        }
        Object[] args = param.getArgs();
        if (args != null) {
            for (Object arg : args) {
                if (arg instanceof ClassLoader loader) {
                    return loader;
                }
            }
        }
        return null;
    }

    private void dispatchExistingClassLoaders(List<InputMethodDexHelper.Loader> enabledLoaders) {
        List<ClassLoader> candidates = new ArrayList<>();

        List<?> saved = getHotReloadRuntimeState(HOT_RELOAD_IME_CLASSLOADERS_KEY, List.class);
        if (saved != null) {
            synchronized (saved) {
                for (Object item : saved) {
                    if (item instanceof WeakReference<?> ref) {
                        Object value = ref.get();
                        if (value instanceof ClassLoader loader && !candidates.contains(loader)) {
                            candidates.add(loader);
                        }
                    } else if (item instanceof ClassLoader loader && !candidates.contains(loader)) {
                        candidates.add(loader);
                    }
                }
            }
        }

        probeLoadedPluginClassLoaders(candidates);

        for (ClassLoader loader : candidates) {
            rememberClassLoader(loader);
            dispatchToClassLoader(loader, enabledLoaders);
        }
    }

    private void probeLoadedPluginClassLoaders(List<ClassLoader> out) {
        for (String holderName : PROBE_HOLDER_CLASSES) {
            Class<?> holder = findClassIfExists(holderName, null);
            if (holder == null) {
                continue;
            }
            try {
                for (Field field : holder.getDeclaredFields()) {
                    if (!Modifier.isStatic(field.getModifiers())) {
                        continue;
                    }
                    field.setAccessible(true);
                    Object value = field.get(null);
                    if (value == null) {
                        continue;
                    }
                    ClassLoader candidate = value instanceof ClassLoader
                        ? (ClassLoader) value
                        : value.getClass().getClassLoader();
                    if (candidate != null
                        && !out.contains(candidate)
                        && isImePluginClassLoader(candidate)) {
                        out.add(candidate);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private boolean isImePluginClassLoader(ClassLoader loader) {
        return InputMethodBottomManagerHelper.findBottomManagerClass(loader) != null
            || findClassIfExists("com.miui.inputmethod.MiuiClipboardManager", loader) != null
            || findClassIfExists("com.miui.inputmethod.InputMethodClipboardPhrasePopupView", loader) != null;
    }

    @SuppressWarnings("unchecked")
    private void rememberClassLoader(ClassLoader loader) {
        List<WeakReference<ClassLoader>> refs;
        List<?> existing = getHotReloadRuntimeState(HOT_RELOAD_IME_CLASSLOADERS_KEY, List.class);
        if (existing instanceof List<?>) {
            refs = (List<WeakReference<ClassLoader>>) existing;
        } else {
            refs = Collections.synchronizedList(new ArrayList<>());
            putHotReloadRuntimeState(HOT_RELOAD_IME_CLASSLOADERS_KEY, refs);
        }
        synchronized (refs) {
            boolean present = false;
            Iterator<WeakReference<ClassLoader>> it = refs.iterator();
            while (it.hasNext()) {
                ClassLoader existingLoader = it.next().get();
                if (existingLoader == null) {
                    it.remove();
                } else if (existingLoader == loader) {
                    present = true;
                }
            }
            if (!present) {
                refs.add(new WeakReference<>(loader));
            }
        }
    }

    private void dispatchToClassLoader(
        ClassLoader imeClassLoader,
        List<InputMethodDexHelper.Loader> enabledLoaders
    ) {
        Set<String> completed;
        synchronized (mCompletedLoadersByClassLoader) {
            completed = mCompletedLoadersByClassLoader.computeIfAbsent(
                imeClassLoader, ignored -> Collections.synchronizedSet(new HashSet<>()));
        }
        InputMethodDexHelper.dispatchLoaders(
            TAG, getPackageName(), imeClassLoader, enabledLoaders, completed);
    }

    private List<InputMethodDexHelper.Loader> buildEnabledLoaders() {
        List<InputMethodDexHelper.Loader> enabledLoaders = new ArrayList<>(4);

        if (PrefsBridge.getBoolean("various_phrase_clipboardlist")) {
            enabledLoaders.add(InputMethodDexHelper.loader(
                "ClipboardUnlock",
                classLoader -> new ClipboardUnlock().initLoader(classLoader)
            ));
        }

        if (PrefsBridge.getBoolean("add_clipboard_clear")) {
            enabledLoaders.add(InputMethodDexHelper.loader(
                "ClearClipboard",
                classLoader -> new ClearClipboard().initLoader(classLoader)
            ));
        }

        if (InputMethodConfig.shouldHookMiuiIme(getPackageName())) {
            enabledLoaders.add(InputMethodDexHelper.loader(
                "UnlockIme",
                classLoader -> new UnlockIme().initLoader(classLoader)
            ));
        }

        if (InputMethodConfig.shouldHookAospIme(getPackageName())) {
            enabledLoaders.add(InputMethodDexHelper.loader(
                "MiAospIme",
                classLoader -> new MiAospIme().initLoader(classLoader)
            ));
        }

        return enabledLoaders;
    }
}
