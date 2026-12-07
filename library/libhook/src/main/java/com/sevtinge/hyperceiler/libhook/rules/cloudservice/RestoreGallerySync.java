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
package com.sevtinge.hyperceiler.libhook.rules.cloudservice;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.content.ContentResolver;
import android.content.Context;
import android.os.Bundle;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import com.sevtinge.hyperceiler.libhook.utils.api.ContextUtils;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook;

/**
 * 国际版 ROM 上，CloudService 会无条件执行相册云同步终止逻辑
 * （ServiceTerminatedHelper：setIsSyncable(gallery, 0) + setSyncAutomatically(gallery, false)），
 * 导致服务器仍支持相册同步的账号（如中国区）也无法同步。
 *
 * 当用户在相册选择小米云作为备份服务器（gallery_backup_server == 1）且小米账号注册区域为 CN 时，
 * 拦截上述两个写入，并在 CloudService 启动后按需修复同步状态。
 */
public class RestoreGallerySync extends BaseHook {
    private static final String TAG = "RestoreGallerySync";
    private static final String AUTHORITY = "com.miui.gallery.cloud.provider";
    private static final String ACCOUNT_TYPE = "com.xiaomi";

    private static final int ACCOUNT_UNKNOWN = 1;
    private static final int ACCOUNT_CN = 2;
    private static final int ACCOUNT_NON_CN = 3;

    private static volatile int sAccountRegionState = ACCOUNT_UNKNOWN;

    @Override
    public void init() {
        findAndHookMethod(ContentResolver.class, "setIsSyncable",
            Account.class, String.class, int.class, new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    Object[] args = param.getArgs();
                    if (args != null && args.length == 3
                        && AUTHORITY.equals(args[1])
                        && args[2] instanceof Integer value
                        && value <= 0
                        && isCnAccount()) {
                        param.setResult(null);
                    }
                }
            });
        findAndHookMethod(ContentResolver.class, "setSyncAutomatically",
            Account.class, String.class, boolean.class, new IMethodHook() {
                @Override
                public void before(HookParam param) {
                    Object[] args = param.getArgs();
                    if (args != null && args.length == 3
                        && AUTHORITY.equals(args[1])
                        && Boolean.FALSE.equals(args[2])
                        && isCnAccount()) {
                        param.setResult(null);
                    }
                }
            });
        repairAsync();
    }

    private static int resolveAccountRegionState() {
        int state = sAccountRegionState;
        if (state != ACCOUNT_UNKNOWN) {
            return state;
        }
        Context context = ContextUtils.getContext(ContextUtils.FLAG_ALL);
        if (context == null) {
            return ACCOUNT_UNKNOWN;
        }
        try {
            AccountManager accountManager = AccountManager.get(context);
            Account[] accounts = accountManager.getAccountsByType(ACCOUNT_TYPE);
            if (accounts.length == 0) {
                return ACCOUNT_UNKNOWN;
            }
            String region = accountManager.getUserData(accounts[0], "acc_user_region");
            if (region == null || region.isEmpty()) {
                return ACCOUNT_UNKNOWN;
            }
            state = "CN".equalsIgnoreCase(region) ? ACCOUNT_CN : ACCOUNT_NON_CN;
            sAccountRegionState = state;
            XposedLog.i(TAG, "account region: " + region);
            return state;
        } catch (Throwable t) {
            XposedLog.w(TAG, "check account region failed", t);
            return ACCOUNT_UNKNOWN;
        }
    }

    private static boolean isCnAccount() {
        return resolveAccountRegionState() == ACCOUNT_CN;
    }

    private void repairAsync() {
        Thread thread = new Thread(() -> {
            for (int i = 0; i < 30; i++) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                try {
                    Context context = ContextUtils.getContext(ContextUtils.FLAG_ALL);
                    if (context == null) {
                        Thread.sleep(2000);
                        continue;
                    }
                    int regionState = resolveAccountRegionState();
                    if (regionState == ACCOUNT_NON_CN) {
                        return;
                    }
                    if (regionState != ACCOUNT_CN) {
                        Thread.sleep(2000);
                        continue;
                    }
                    Account[] accounts = AccountManager.get(context).getAccountsByType(ACCOUNT_TYPE);
                    if (accounts.length == 0) {
                        XposedLog.i(TAG, "no xiaomi account, skip repair");
                        return;
                    }
                    Account account = accounts[0];
                    boolean alreadySyncable = ContentResolver.getIsSyncable(account, AUTHORITY) > 0
                        && ContentResolver.getSyncAutomatically(account, AUTHORITY);
                    if (alreadySyncable) {
                        return;
                    }
                    ContentResolver.setIsSyncable(account, AUTHORITY, 1);
                    ContentResolver.setSyncAutomatically(account, AUTHORITY, true);
                    Bundle extras = new Bundle();
                    extras.putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true);
                    extras.putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true);
                    ContentResolver.requestSync(account, AUTHORITY, extras);
                    XposedLog.i(TAG, "gallery sync state repaired");
                    return;
                } catch (InterruptedException ignored) {
                    return;
                } catch (Throwable t) {
                    try {
                        Thread.sleep(2000);
                    } catch (InterruptedException ignored) {
                        return;
                    }
                }
            }
            XposedLog.w(TAG, "repair timeout, give up");
        }, "HC-RestoreGallerySync");
        thread.setDaemon(true);
        registerHotReloadCleanup(thread::interrupt);
        thread.start();
    }
}
