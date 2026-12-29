package com.sevtinge.hyperceiler.home.task;

import static com.sevtinge.hyperceiler.utils.NoticeProcessor.isNeedShowTosDialog;

import android.content.Context;

import androidx.fragment.app.FragmentActivity;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.common.utils.shell.ShellInit;
import com.sevtinge.hyperceiler.home.banner.HomePageBannerManager;
import com.sevtinge.hyperceiler.home.manager.PageDecorator;
import com.sevtinge.hyperceiler.libhook.utils.api.ThreadPoolManager;
import com.sevtinge.hyperceiler.libhook.utils.pkg.CheckModifyUtils;
import com.sevtinge.hyperceiler.search.SearchHelper;
import com.sevtinge.hyperceiler.utils.LSPosedScopeHelper;
import com.sevtinge.hyperceiler.utils.LanguageHelper;
import com.sevtinge.hyperceiler.utils.LogServiceUtils;
import com.sevtinge.hyperceiler.utils.NoticeProcessor;
import com.sevtinge.hyperceiler.utils.ScopeManager;

import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.service.XposedServiceHelper;

/** 按应用和首页的生命周期执行初始化。首页预取仅使用应用上下文，界面操作仍在主线程完成。 */
public final class AppInitializer {
    private AppInitializer() {}

    public static void attach(Context context) {
        if (context instanceof XposedServiceHelper.OnServiceListener listener) {
            XposedServiceHelper.registerListener(listener);
        }
        PrefsBridge.initForApp(context);
    }

    public static void initOnAppCreate(Context context) {
        LanguageHelper.init(context);
        if (ScopeManager.getService() != null) LSPosedScopeHelper.init();
    }

    public static void initOnActivityCreate(FragmentActivity activity) {
        HomePageBannerManager.prepareSignature(activity);
        PageDecorator.decorate(activity);
        LogServiceUtils.init(activity);
    }

    public static void initOnActivityPostFirstFrame(FragmentActivity activity) {
        Context app = activity.getApplicationContext();
        Deferred.checkNotice(app, activity);
        Deferred.checkPackages(app);
        // 索引方法内部已提交后台任务，避免额外占用一个线程再次转发。
        SearchHelper.initIndex(app, false);
    }

    private static final class Deferred {
        private static final AtomicBoolean checkingPackages = new AtomicBoolean();
        // 仅在主线程读写。页面重建时让新页面接收正在请求的公告，不保留旧页面。
        private static WeakReference<FragmentActivity> noticeTarget;

        static void checkNotice(Context app, FragmentActivity activity) {
            boolean pending = noticeTarget != null;
            noticeTarget = new WeakReference<>(activity);
            if (pending) return;
            ThreadPoolManager.execute(() -> {
                NoticeProcessor.NoticeResult result = NoticeProcessor.process(app);
                boolean tos = isNeedShowTosDialog(result);
                app.getMainExecutor().execute(() -> showNotice(result, tos));
            });
        }

        private static void showNotice(NoticeProcessor.NoticeResult result, boolean tos) {
            FragmentActivity target = noticeTarget.get();
            noticeTarget = null;
            if (result == null || target == null || target.isFinishing() || target.isDestroyed()) return;
            if (tos) NoticeProcessor.showTosDialog(target, result);
            if (result.id() != -100 && !target.isFinishing() && !target.isDestroyed()) {
                NoticeProcessor.showNoticeDialog(target, result);
            }
        }

        static void checkPackages(Context app) {
            if (!checkingPackages.compareAndSet(false, true)) return;
            ThreadPoolManager.execute(() -> {
                try {
                    // 首页未实现任何命令回调。使用无监听初始化，避免常驻进程持有已退出的页面。
                    ShellInit.init();
                    checkAppMod(app, "com.miui.securitycenter");
                    checkAppMod(app, "com.android.camera");
                    checkAppMod(app, "com.miui.home");
                } finally {
                    checkingPackages.set(false);
                }
            });
        }

        private static void checkAppMod(Context app, String pkg) {
            boolean modified = CheckModifyUtils.INSTANCE.isApkModified(app, pkg, CheckModifyUtils.XIAOMI_SIGNATURE);
            CheckModifyUtils.INSTANCE.setCheckResult(pkg, modified);
        }
    }
}
