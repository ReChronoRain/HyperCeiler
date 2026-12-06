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

package com.sevtinge.hyperceiler.libhook.rules.various.clipboard;

import android.content.ClipData;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/**
 * 解除输入法剪贴板限制（运行在输入法进程中）。
 */
public class ClipboardUnlock {
    private static final String TAG = "ClipboardUnlock";
    private static final int UNLOCKED_CLIP_CONTENT_SIZE = 500_000;

    public boolean initLoader(ClassLoader classLoader) {
        Class<?> mgrCls = BaseHook.findClassIfExists(
            "com.miui.inputmethod.MiuiClipboardManager", classLoader);
        if (mgrCls == null) {
            return false;
        }
        hookMaxClipContentSize(mgrCls);
        hookProcessSingleItem(mgrCls);
        return true;
    }

    private void hookMaxClipContentSize(Class<?> mgrCls) {
        try {
            int original = BaseHook.getStaticIntField(mgrCls, "MAX_CLIP_CONTENT_SIZE");
            BaseHook.setStaticIntField(mgrCls, "MAX_CLIP_CONTENT_SIZE", UNLOCKED_CLIP_CONTENT_SIZE);
            BaseHook.registerHotReloadCleanup(() -> {
                try {
                    BaseHook.setStaticIntField(mgrCls, "MAX_CLIP_CONTENT_SIZE", original);
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable t) {
            XposedLog.e(TAG, "Failed to set MAX_CLIP_CONTENT_SIZE: " + t.getMessage());
        }
    }

    private void hookProcessSingleItem(Class<?> mgrCls) {
        try {
            BaseHook.findAndHookMethod(
                mgrCls,
                "processSingleItemOfClipData",
                ClipData.class, String.class,
                new IMethodHook() {
                    @Override
                    public void before(HookParam param) {
                        try {
                            Class<?> cls = param.getThisObject().getClass();
                            BaseHook.setStaticIntField(cls, "MAX_CLIP_CONTENT_SIZE", Integer.MAX_VALUE);
                        } catch (Throwable t) {
                            XposedLog.e(TAG, "processSingleItem before: " + t.getMessage());
                        }
                    }

                    @Override
                    public void after(HookParam param) {
                        try {
                            Class<?> cls = param.getThisObject().getClass();
                            BaseHook.setStaticIntField(cls, "MAX_CLIP_CONTENT_SIZE", UNLOCKED_CLIP_CONTENT_SIZE);
                        } catch (Throwable t) {
                            XposedLog.e(TAG, "processSingleItem after: " + t.getMessage());
                        }
                    }
                }
            );
        } catch (Throwable t) {
            XposedLog.e(TAG, "Failed to hook processSingleItemOfClipData: " + t.getMessage());
        }
    }
}
