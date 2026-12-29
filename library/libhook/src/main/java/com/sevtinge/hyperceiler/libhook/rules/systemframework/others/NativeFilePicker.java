package com.sevtinge.hyperceiler.libhook.rules.systemframework.others;

import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.util.ArrayList;
import java.util.List;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class NativeFilePicker extends BaseHook {
    @Override
    public void init() {
        findAndHookMethod("com.android.server.wm.ActivityTaskManagerServiceImpl", "mayReferToFileExplore", Intent.class, String.class, new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object request = param.getArgs()[0];
                if (isPickRequest(request)) param.setResult(request);
            }
        });

        findAndHookMethod("com.android.server.pm.ComputerEngine", "queryIntentActivitiesInternal", Intent.class, String.class, long.class, long.class, int.class, int.class, int.class, boolean.class, boolean.class, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                if (!isPickRequest(param.getArgs()[0]) || !(param.getResult() instanceof List<?> list)) return;
                // 原厂可能复用或返回只读列表。首次遇到目标才复制，且不能移除最后一个可用入口。
                ArrayList<Object> filtered = null;
                boolean alternative = false;
                for (int i = 0; i < list.size(); i++) {
                    Object entry = list.get(i);
                    ActivityInfo info = entry instanceof ResolveInfo item ? item.activityInfo : null;
                    if (info != null && "com.android.photopicker.hyper.HyperMainActivity".equals(info.name)) {
                        if (filtered == null) filtered = new ArrayList<>(list.subList(0, i));
                    } else {
                        if (info != null) alternative = true;
                        if (filtered != null) filtered.add(entry);
                    }
                }
                if (alternative && filtered != null) param.setResult(filtered);
            }
        });
    }

    // 只对文件和照片选择请求生效，普通查询和指定包名或组件的请求直接交还系统。
    private static boolean isPickRequest(Object value) {
        if (!(value instanceof Intent intent) || intent.getComponent() != null || intent.getPackage() != null) return false;
        String action = intent.getAction();
        return Intent.ACTION_GET_CONTENT.equals(action) || Intent.ACTION_OPEN_DOCUMENT.equals(action)
            || Intent.ACTION_OPEN_DOCUMENT_TREE.equals(action) || Intent.ACTION_PICK.equals(action)
            || "android.provider.action.PICK_IMAGES".equals(action);
    }
}
