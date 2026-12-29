package com.sevtinge.hyperceiler.home;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.os.LocaleList;
import android.os.Process;
import android.text.TextUtils;

import com.sevtinge.hyperceiler.utils.AppIconCache;
import com.sevtinge.hyperceiler.utils.LanguageHelper;
import com.sevtinge.hyperceiler.utils.ThreadUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class IconTitleLoader {

    private static final Map<String, CharSequence> sLabelCache = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> sRuntimeCache = new ConcurrentHashMap<>();
    private static final AtomicInteger sLabelCacheGeneration = new AtomicInteger();
    private static final Map<String, List<LoadCallback>> sInFlightCallbacks = new ConcurrentHashMap<>();
    private static final AtomicInteger sWorkerSeq = new AtomicInteger();
    private static final ExecutorService sIconExecutor = Executors.newFixedThreadPool(2, r ->
        new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            r.run();
        }, "IconLoader-" + sWorkerSeq.incrementAndGet())
    );

    public record AppInfo(Drawable icon, CharSequence label, boolean hyperOsRuntime) {
    }

    /**
     * 同步查缓存，供首页预加载后的场景直接复用。
     * 图标缓存按包名和尺寸区分，避免不同列表互相串尺寸。
     */
    public static AppInfo getCached(Context context, String pkg, int iconSizePx) {
        return getCached(context, pkg, iconSizePx, getLocaleTag(context));
    }

    private static AppInfo getCached(Context context, String pkg, int iconSizePx, String localeTag) {
        CharSequence label = sLabelCache.get(buildLabelCacheKey(pkg, localeTag));
        Drawable icon = AppIconCache.getCached(context, pkg, iconSizePx);
        Boolean runtime = sRuntimeCache.get(pkg);
        if (label == null || icon == null || runtime == null) {
            return null;
        }
        return new AppInfo(icon, label, runtime);
    }

    public static void load(Context context, String pkg, int iconSizePx, LoadCallback callback) {
        Context labelContext = context;
        Context appContext = context.getApplicationContext();
        Locale locale = getLocaleSnapshot(labelContext);
        String localeTag = locale.toLanguageTag();
        int generation = sLabelCacheGeneration.get();
        // 同一次加载使用同一份语言快照，后续请求仍重新读取应用语言。
        AppInfo cached = getCached(labelContext, pkg, iconSizePx, localeTag);
        if (cached != null) {
            callback.onReady(cached);
            return;
        }

        String requestKey = pkg + "#" + iconSizePx + "#" + localeTag + "#" + generation;
        final boolean[] shouldSubmit = {false};
        sInFlightCallbacks.compute(requestKey, (k, existing) -> {
            if (existing == null) {
                shouldSubmit[0] = true;
                List<LoadCallback> list = new ArrayList<>(2);
                list.add(callback);
                return list;
            }
            existing.add(callback);
            return existing;
        });
        if (!shouldSubmit[0]) {
            return;
        }

        sIconExecutor.execute(() -> {
            AppInfo result = null;
            try {
                result = loadSync(labelContext, appContext, pkg, iconSizePx, locale, localeTag, generation);
            } catch (Exception ignored) {
            } finally {
                List<LoadCallback> callbacks = sInFlightCallbacks.remove(requestKey);
                AppInfo finalResult = result;
                if (finalResult != null && callbacks != null && !callbacks.isEmpty()) {
                    ThreadUtils.postOnMainThread(() -> {
                        if (generation == sLabelCacheGeneration.get()) {
                            for (LoadCallback cb : callbacks) {
                                cb.onReady(finalResult);
                            }
                        }
                    });
                }
            }
        });
    }

    /**
     * 批量预加载首页应用名、Runtime 标记和指定尺寸图标，全部完成后回到主线程。
     * 已缓存的包名会被跳过。
     */
    public static void preloadAll(Context context, List<String> packageNames, int iconSizePx, Runnable onComplete) {
        Context labelContext = context;
        Context appContext = context.getApplicationContext();
        Locale locale = getLocaleSnapshot(labelContext);
        String localeTag = locale.toLanguageTag();
        int generation = sLabelCacheGeneration.get();
        List<String> toLoad = new ArrayList<>();
        for (String pkg : packageNames) {
            if (pkg != null && (sLabelCache.get(buildLabelCacheKey(pkg, localeTag)) == null
                || AppIconCache.getCached(appContext, pkg, iconSizePx) == null
                || !sRuntimeCache.containsKey(pkg))) {
                toLoad.add(pkg);
            }
        }

        if (toLoad.isEmpty()) {
            if (onComplete != null) {
                onComplete.run();
            }
            return;
        }

        CountDownLatch latch = onComplete != null ? new CountDownLatch(toLoad.size()) : null;
        for (String pkg : toLoad) {
            sIconExecutor.execute(() -> {
                try {
                    if (generation == sLabelCacheGeneration.get()
                        && (sLabelCache.get(buildLabelCacheKey(pkg, localeTag)) == null
                            || AppIconCache.getCached(appContext, pkg, iconSizePx) == null
                            || !sRuntimeCache.containsKey(pkg))) {
                        loadSync(labelContext, appContext, pkg, iconSizePx, locale, localeTag, generation);
                    }
                } catch (Exception ignored) {
                } finally {
                    if (latch != null) {
                        latch.countDown();
                    }
                }
            });
        }

        if (latch != null) {
            ThreadUtils.getBackgroundExecutor().execute(() -> {
                try {
                    latch.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {}
                ThreadUtils.postOnMainThread(() -> {
                    if (generation == sLabelCacheGeneration.get()) {
                        onComplete.run();
                    }
                });
            });
        }
    }

    private static AppInfo loadSync(
        Context labelContext,
        Context appContext,
        String pkg,
        int iconSizePx,
        Locale locale,
        String localeTag,
        int generation
    ) throws PackageManager.NameNotFoundException {
        PackageManager pm = labelContext.getPackageManager();
        ApplicationInfo info = pm.getApplicationInfo(pkg, PackageManager.GET_META_DATA);
        String labelCacheKey = buildLabelCacheKey(pkg, localeTag);
        CharSequence label = sLabelCache.get(labelCacheKey);
        if (label == null) {
            label = loadLabel(labelContext, info, pm, locale);
            if (generation == sLabelCacheGeneration.get()) {
                sLabelCache.put(labelCacheKey, label);
            }
        }
        Drawable icon = AppIconCache.loadIcon(appContext, pkg, iconSizePx);
        if (icon == null) {
            icon = info.loadIcon(pm);
        }
        boolean runtime = info.metaData != null && info.metaData.getBoolean("hyperos_package", false);
        if (generation == sLabelCacheGeneration.get()) {
            sRuntimeCache.put(pkg, runtime);
        }
        return new AppInfo(icon, label, runtime);
    }

    public static void clearLabelCache() {
        sLabelCache.clear();
        sRuntimeCache.clear();
        sLabelCacheGeneration.incrementAndGet();
    }

    private static String buildLabelCacheKey(String pkg, String localeTag) {
        return pkg + "#" + localeTag;
    }

    private static CharSequence loadLabel(Context context, ApplicationInfo info, PackageManager pm, Locale locale) {
        if (info.nonLocalizedLabel != null) {
            return info.nonLocalizedLabel;
        }
        if (info.labelRes != 0 && !matchesSystemPrimaryLocale(locale)) {
            try {
                Context packageContext = context.createPackageContext(info.packageName, 0);
                Configuration configuration = new Configuration(packageContext.getResources().getConfiguration());
                LocaleList localeList = new LocaleList(locale);
                configuration.setLocales(localeList);
                configuration.setLocale(locale);
                Context localizedPackageContext = packageContext.createConfigurationContext(configuration);
                CharSequence localized = localizedPackageContext.getText(info.labelRes);
                if (!TextUtils.isEmpty(localized)) {
                    return localized;
                }
            } catch (Exception ignored) {
            }
        }

        CharSequence fallback = info.loadLabel(pm);
        return TextUtils.isEmpty(fallback) ? info.packageName : fallback;
    }

    private static boolean matchesSystemPrimaryLocale(Locale locale) {
        if (locale == null) {
            return true;
        }
        try {
            LocaleList systemLocales = Resources.getSystem().getConfiguration().getLocales();
            if (!systemLocales.isEmpty()) {
                Locale sys = systemLocales.get(0);
                return locale.getLanguage().equals(sys.getLanguage())
                    && locale.getCountry().equals(sys.getCountry())
                    && locale.getScript().equals(sys.getScript());
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static Locale getLocaleSnapshot(Context context) {
        return LanguageHelper.getCurrentLocale(context);
    }

    private static String getLocaleTag(Context context) {
        return getLocaleSnapshot(context).toLanguageTag();
    }

    public interface LoadCallback {
        void onReady(AppInfo info);
    }
}
