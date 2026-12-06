package com.sevtinge.hyperceiler.libhook.base;

import android.content.res.AssetManager;
import android.content.res.Resources;
import android.content.res.loader.ResourcesLoader;
import android.content.res.loader.ResourcesProvider;
import android.os.Build;

import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Adapts EzHookTool 1.3.0 resource retirement to Android's shared ApkAssets lifetime. */
public final class ModuleResourceRetirement {
    private static final String RETIRED_LOADERS_KEY = "ModuleResourceRetirement.retiredLoaders";

    private static volatile boolean sGetLoadersResolved = false;
    private static volatile Method sAssetManagerGetLoaders = null;
    private static volatile Method sResourcesGetLoaders = null;

    private final ResourcesLoader oldLoader;
    private final ResourcesProvider oldProvider;
    private final List<?> oldResources;

    private ModuleResourceRetirement(ResourcesLoader loader, ResourcesProvider provider,
                                     List<?> resources) {
        oldLoader = loader;
        oldProvider = provider;
        oldResources = resources;
    }

    static ModuleResourceRetirement prepare(Object savedState) {
        if (!(savedState instanceof Object[] snapshot) || snapshot.length < 9
                || snapshot[8] == null) return null;
        // This schema belongs to the pinned EzHookTool dependency. Do not silently patch a
        // different version's state: the provider is native resource ownership information.
        if (!"EzXposed.TargetSnapshot".equals(snapshot[0])
                || !Integer.valueOf(2).equals(snapshot[1])) {
            throw new IllegalStateException("Unsupported EzXposed resource reload snapshot");
        }
        if (!(snapshot[8] instanceof Object[] resources)) {
            throw new IllegalStateException("Invalid EzXposed resource reload state");
        }
        // Older snapshots carried no owned provider and cannot explicitly close its ApkAssets.
        if (resources.length < 4 || resources[3] == null) return null;
        if (!(resources[1] instanceof ResourcesLoader loader)
                || !(resources[2] instanceof List<?> attached)
                || !(resources[3] instanceof ResourcesProvider provider)) {
            throw new IllegalStateException("Invalid EzXposed resource provider ownership");
        }
        Object[] safeResources = resources.clone();
        // EzResources still migrates every Resources and rolls back normally. This adapter
        // takes over the final provider release so the library will not call provider.close().
        safeResources[3] = null;
        snapshot[8] = safeResources;
        return new ModuleResourceRetirement(loader, provider, attached);
    }

    ResourcesLoader getOldLoader() {
        return oldLoader;
    }

    boolean finish() {
        for (Object resource : oldResources) {
            if (resource instanceof Resources res) {
                List<?> loaders = readLoaders(res);
                if (loaders == null) return false;
                if (loaders.contains(oldLoader)) {
                    try {
                        res.removeLoaders(oldLoader);
                    } catch (Throwable t) {
                        return false;
                    }
                    loaders = readLoaders(res);
                    if (loaders == null || loaders.contains(oldLoader)) return false;
                }
            }
        }
        oldLoader.removeProvider(oldProvider);
        // Never close the provider here. ResourcesManager caches weak ResourcesImpl entries,
        // and a live Theme can keep an old AssetManager/ApkAssets reachable after all tracked
        // Resources have switched loaders. close() destroys that shared native table outright.
        // Once detached, the provider/ApkAssets are collected with their last Java reference.
        return true;
    }

    static void rememberRetiredLoader(@Nullable ResourcesLoader loader) {
        if (loader == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        List<?> existing = BaseHook.getHotReloadRuntimeState(RETIRED_LOADERS_KEY, List.class);
        ArrayList<WeakReference<ResourcesLoader>> updated = new ArrayList<>();
        boolean alreadyTracked = false;
        if (existing != null) {
            for (Object entry : existing) {
                if (entry instanceof WeakReference<?> ref && ref.get() instanceof ResourcesLoader prev) {
                    if (prev == loader) alreadyTracked = true;
                    updated.add(new WeakReference<>(prev));
                }
            }
        }
        if (!alreadyTracked) {
            updated.add(new WeakReference<>(loader));
        }
        BaseHook.putHotReloadRuntimeState(RETIRED_LOADERS_KEY, updated);
    }

    public static void detachRetiredLoaders(@Nullable Resources resources) {
        if (resources == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        List<?> existing = BaseHook.getHotReloadRuntimeState(RETIRED_LOADERS_KEY, List.class);
        if (existing == null || existing.isEmpty()) return;
        List<?> activeLoaders = readLoaders(resources);
        for (Object entry : existing) {
            if (!(entry instanceof WeakReference<?> ref)) continue;
            if (!(ref.get() instanceof ResourcesLoader stale)) continue;
            if (activeLoaders != null && !activeLoaders.contains(stale)) continue;
            try {
                resources.removeLoaders(stale);
            } catch (Throwable ignored) {
            }
        }
    }

    @Nullable
    private static List<?> readLoaders(Resources res) {
        resolveGetLoadersMethods();
        Method amGetLoaders = sAssetManagerGetLoaders;
        if (amGetLoaders != null) {
            try {
                AssetManager assets = res.getAssets();
                if (assets != null && amGetLoaders.invoke(assets) instanceof List<?> loaders) {
                    return loaders;
                }
            } catch (Throwable ignored) {
            }
        }
        Method resGetLoaders = sResourcesGetLoaders;
        if (resGetLoaders != null) {
            try {
                if (resGetLoaders.invoke(res) instanceof List<?> loaders) {
                    return loaders;
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static void resolveGetLoadersMethods() {
        if (sGetLoadersResolved) return;
        try {
            Method m = AssetManager.class.getDeclaredMethod("getLoaders");
            m.setAccessible(true);
            sAssetManagerGetLoaders = m;
        } catch (Throwable ignored) {
        }
        try {
            Method m = Resources.class.getDeclaredMethod("getLoaders");
            m.setAccessible(true);
            sResourcesGetLoaders = m;
        } catch (Throwable ignored) {
        }
        sGetLoadersResolved = true;
    }
}
