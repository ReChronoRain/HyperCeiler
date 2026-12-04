package com.sevtinge.hyperceiler.libhook.base;

import android.content.res.Resources;
import android.content.res.loader.ResourcesLoader;
import android.content.res.loader.ResourcesProvider;

import java.lang.reflect.Method;
import java.util.List;

/** Adapts EzHookTool 1.3.0 resource retirement to Android's shared ApkAssets lifetime. */
final class ModuleResourceRetirement {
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

    boolean finish() {
        Method getLoaders;
        try {
            getLoaders = Resources.class.getDeclaredMethod("getLoaders");
            getLoaders.setAccessible(true);
        } catch (ReflectiveOperationException | SecurityException e) {
            return false;
        }
        for (Object resource : oldResources) {
            if (resource instanceof Resources res) {
                try {
                    if (!(getLoaders.invoke(res) instanceof List<?> loaders)
                            || loaders.contains(oldLoader)) return false;
                } catch (ReflectiveOperationException e) {
                    return false;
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
}
