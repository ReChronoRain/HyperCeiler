/*
 * This file is part of HyperCeiler.

 * HyperCeiler is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.

 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.

 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.

 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen;

import android.content.Context;
import android.widget.Toast;

import com.sevtinge.hyperceiler.libhook.base.BaseHook;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

public class DisableUnlockByBleToast extends BaseHook {
    private static final String BLE_UNLOCK_RES_NAME =
        "com.android.systemui:string/miui_keyguard_ble_unlock_succeed_msg";

    private final ThreadLocal<Integer> mBleUnlockDepth = ThreadLocal.withInitial(() -> 0);
    private final AtomicBoolean mToastHooksInstalled = new AtomicBoolean(false);
    private final Set<Toast> mBlockedToasts =
        Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    @Override
    public void init() {
        IMethodHook bleScopeHook = new IMethodHook() {
            @Override
            public void before(HookParam param) {
                ensureToastHooksInstalled();
                Integer depth = mBleUnlockDepth.get();
                mBleUnlockDepth.set((depth == null ? 0 : depth) + 1);
            }

            @Override
            public void after(HookParam param) {
                Integer depth = mBleUnlockDepth.get();
                int next = (depth == null ? 0 : depth) - 1;
                if (next <= 0) {
                    mBleUnlockDepth.remove();
                } else {
                    mBleUnlockDepth.set(next);
                }
            }
        };

        findAndHookMethod(
            "com.android.keyguard.KeyguardSecurityContainerController$3",
            "dismiss",
            boolean.class,
            int.class,
            boolean.class,
            "com.android.keyguard.KeyguardSecurityModel$SecurityMode",
            bleScopeHook
        );
        findAndHookMethod("com.android.keyguard.MiuiBleUnlockHelper", "tryUnlockByBle", bleScopeHook);
    }

    private void ensureToastHooksInstalled() {
        if (!mToastHooksInstalled.compareAndSet(false, true)) return;

        findAndHookMethod(Toast.class, "makeText", Context.class, int.class, int.class, new IMethodHook() {
            @Override
            public void after(HookParam param) {
                Integer depth = mBleUnlockDepth.get();
                if (depth == null || depth <= 0) return;
                Context ctx = (Context) param.getArgs()[0];
                int resId = (int) param.getArgs()[1];
                if (ctx == null) return;
                try {
                    String resName = ctx.getResources().getResourceName(resId);
                    if (Objects.equals(resName, BLE_UNLOCK_RES_NAME) && param.getResult() instanceof Toast toast) {
                        mBlockedToasts.add(toast);
                    }
                } catch (Throwable ignored) {
                }
            }
        });

        findAndHookMethod(Toast.class, "show", new IMethodHook() {
            @Override
            public void before(HookParam param) {
                Object self = param.getThisObject();
                if (self instanceof Toast toast && mBlockedToasts.remove(toast)) {
                    param.setResult(null);
                }
            }
        });
    }
}
