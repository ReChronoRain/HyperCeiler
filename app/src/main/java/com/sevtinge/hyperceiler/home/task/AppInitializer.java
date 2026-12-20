package com.sevtinge.hyperceiler.home.task;

import android.content.Context;

import androidx.fragment.app.FragmentActivity;

/**
 * 初始化调度中心
 */
public class AppInitializer {

    public static void attach(Context context) {
        AppTaskManager.attach(context);
        TaskRunner.getInstance().start();
    }

    public static void initOnAppCreate(Context context) {
        AppTaskManager.setupAppTasks(context);
        TaskRunner.getInstance().start();
    }

    public static void initOnActivityCreate(FragmentActivity activity, Context context) {
        AppTaskManager.setupActivityTasks(activity, context);
        TaskRunner.getInstance().start();
    }

    public static void initOnActivityPostFirstFrame(FragmentActivity activity, Context context) {
        AppTaskManager.setupDeferredActivityTasks(activity, context);
        TaskRunner.getInstance().start();
    }
}
