package com.sevtinge.hyperceiler.home.task;

import static com.sevtinge.hyperceiler.utils.NoticeProcessor.isNeedShowTosDialog;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import androidx.fragment.app.FragmentActivity;

import com.sevtinge.hyperceiler.common.utils.PrefsBridge;
import com.sevtinge.hyperceiler.common.utils.shell.IResult;
import com.sevtinge.hyperceiler.common.utils.shell.ShellInit;
import com.sevtinge.hyperceiler.home.manager.PageDecorator;
import com.sevtinge.hyperceiler.libhook.utils.pkg.CheckModifyUtils;
import com.sevtinge.hyperceiler.search.SearchHelper;
import com.sevtinge.hyperceiler.utils.LSPosedScopeHelper;
import com.sevtinge.hyperceiler.utils.LanguageHelper;
import com.sevtinge.hyperceiler.utils.LogServiceUtils;
import com.sevtinge.hyperceiler.utils.NoticeProcessor;
import com.sevtinge.hyperceiler.utils.ScopeManager;

import java.util.List;

import io.github.libxposed.service.XposedServiceHelper;

/**
 * 业务管理类：定义任务图及原本属于 Activity 的计算逻辑
 */
public class AppTaskManager {

    private static final List<String> CHECK_LIST = List.of(
        "com.miui.securitycenter",
        "com.android.camera",
        "com.miui.home"
    );

    public static void attach(Context context) {
        TaskRunner runner = TaskRunner.getInstance();

        runner.addTask(new Task("attachBaseContext", false) {
            @Override
            public void execute() {
                if (context instanceof XposedServiceHelper.OnServiceListener listener) {
                    XposedServiceHelper.registerListener(listener);
                }
                PrefsBridge.initForApp(context);
            }
        });
    }

    /**
     * 第一阶段任务定义：Application 级别
     */
    public static void setupAppTasks(Context context) {
        TaskRunner runner = TaskRunner.getInstance();

        runner.addTask(new Task("LanguageInit", false) {
            @Override
            public void execute() {
                LanguageHelper.init(context);
            }
        });

        runner.addTask(new Task("BaseEnv", false) {
            @Override
            public void execute() {
                if (ScopeManager.getService() != null) {
                    LSPosedScopeHelper.init();
                }
            }
        });
    }

    /**
     * 第二阶段任务定义：Activity 首帧前必需的轻量 UI 初始化
     */
    public static void setupActivityTasks(FragmentActivity activity, Context context) {
        TaskRunner runner = TaskRunner.getInstance();

        runner.addTask(new Task("UI_Theme", false) {
            @Override
            public void execute() {
                PageDecorator.decorate(activity);
                LogServiceUtils.init(activity);
            }
        });
    }

    /**
     * 第三阶段任务定义：首帧绘制后再启动的异步任务，避免冷启动首帧 CPU 与锁竞争
     */
    public static void setupDeferredActivityTasks(FragmentActivity activity, Context context) {
        TaskRunner runner = TaskRunner.getInstance();
        Context appContext = context.getApplicationContext();

        runner.addTask(new Task("NoticeCheck", true) {
            @Override
            public void execute() {
                NoticeProcessor.NoticeResult result = NoticeProcessor.process(appContext);
                if (result != null) {
                    if (isNeedShowTosDialog(result)) {
                        new Handler(Looper.getMainLooper()).post(() -> {
                            if (!activity.isFinishing() && !activity.isDestroyed()) {
                                NoticeProcessor.showTosDialog(activity, result);
                            }
                        });
                    }
                    if (result.id() != -100) {
                        new Handler(Looper.getMainLooper()).post(() -> {
                            if (!activity.isFinishing() && !activity.isDestroyed()) {
                                NoticeProcessor.showNoticeDialog(activity, result);
                            }
                        });
                    }
                }
            }
        });

        runner.addTask(new Task("BusinessLogic", true, "BaseEnv", "attachBaseContext") {
            @Override
            public void execute() {
                ShellInit.init((IResult) activity);
                for (String pkg : CHECK_LIST) {
                    checkAppMod(appContext, pkg);
                }
            }
        });

        runner.addTask(new Task("UI_Effect", true) {
            @Override
            public void execute() {
                SearchHelper.initIndex(appContext, false);
            }
        });
    }

    private static void checkAppMod(Context context, String pkg) {
        boolean check = CheckModifyUtils.INSTANCE.isApkModified(context, pkg, CheckModifyUtils.XIAOMI_SIGNATURE);
        CheckModifyUtils.INSTANCE.setCheckResult(pkg, check);
    }
}
