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
package com.sevtinge.hyperceiler.libhook.rules.guardprovider;

import static com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion;

import android.content.Context;

import com.sevtinge.hyperceiler.common.log.XposedLog;
import com.sevtinge.hyperceiler.libhook.base.BaseHook;
import io.github.lingqiqi5211.ezhooktool.xposed.java.IReplaceHook;

import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;

import java.lang.reflect.Method;
import java.util.List;

import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam;

public class DisableUploadAppListNew extends BaseHook {
    private static final String MI_ENGINE = "com.miui.guardprovider.engine.mi.MiEngineNG";

    private Method mAntiDefraudAppManagerMethod;
    private Method mAutoUpdateMethod;

    @Override
    protected boolean useDexKit() {
        return true;
    }

    // 改动日志 (2026.12.06)：
    // 本 ROM（guardprovider 1.8.5-20231123.1，OS4.0.8）里没有这段实现，离线反汇编逐条复算：
    //   "AntiDefraudAppManager" 0 命中、"updateAllDetectApps" 0 命中、
    //   "https://flash.sec.miui.com/detect/app" 0 命中；
    //   类 com.miui.guardprovider.engine.mi.MiEngineNG 不存在（只有 engine.mi.MiEngine，扫描引擎宿主）。
    // 也就是说 upstream 2e4de5e74 的 OS4 分支依赖的符号在本 ROM 整包缺失，放宽 matcher 只会撞无关方法。
    // 因此 OS4 两条查询与旧回退统一改成 optionalMemberList（0 命中只得到空列表、不抛异常），
    // 由 init() 判空后安全跳过并说明 ROM 已移除；目标实现若在后续 ROM 回归，查询仍自动恢复。
    // 复算细节见 .tmp/dexlab/pi-DisableUploadAppListNew.md。
    @Override
    protected boolean initDexKit() {
        if (isMoreHyperOSVersion(4f)) {
            List<Method> updateAppList = optionalMemberList("UpdateAppListOS4", bridge ->
                bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                    .usingStrings("AntiDefraudAppManager", "updateAllDetectApps error")
                    .addCaller(MethodMatcher.create().declaredClass(MI_ENGINE))
                    .paramTypes(Context.class)
                    .returnType(void.class))));
            mAntiDefraudAppManagerMethod = updateAppList.size() == 1 ? updateAppList.get(0) : null;

            if (mAntiDefraudAppManagerMethod != null) {
                List<Method> autoUpdate = optionalMemberList("AutoUpdateOS4", bridge ->
                    bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create()
                        .declaredClass(MI_ENGINE)
                        .addInvoke(MethodMatcher.create()
                            .declaredClass(mAntiDefraudAppManagerMethod.getDeclaringClass())
                            .name(mAntiDefraudAppManagerMethod.getName())
                            .paramTypes(Context.class)
                            .returnType(void.class))
                        .paramCount(1)
                        .returnType(void.class))));
                mAutoUpdateMethod = autoUpdate.size() == 1 ? autoUpdate.get(0) : null;
            }
            return true;
        }

        List<Method> antiDefraud = optionalMemberList("AntiDefraudAppManager", bridge -> bridge.findMethod(FindMethod.create()
            .matcher(MethodMatcher.create()
                .usingStrings("AntiDefraudAppManager", "https://flash.sec.miui.com/detect/app")
            )));
        mAntiDefraudAppManagerMethod = antiDefraud.size() == 1 ? antiDefraud.get(0) : null;
        return true;
    }

    @Override
    public void init() {
        if (mAntiDefraudAppManagerMethod == null) {
            XposedLog.w(TAG, getPackageName(), "AntiDefraudAppManager app-list upload is absent in this ROM; skip");
            return;
        }

        if (mAutoUpdateMethod != null) {
            hookAutomaticUpload();
            return;
        }

        com.sevtinge.hyperceiler.libhook.base.BaseHook.hookMethod(mAntiDefraudAppManagerMethod, new IReplaceHook() {
            @Override
            public Object replace(HookParam param) {
                return null;
            }
        });
    }

    private void hookAutomaticUpload() {
        ThreadLocal<Boolean> duringAutoUpdate = new ThreadLocal<>();
        // The same app-list method also handles explicit scan requests.
        var uploadHook = chain(mAntiDefraudAppManagerMethod, invocation ->
            Boolean.TRUE.equals(duringAutoUpdate.get()) ? null : invocation.proceed());
        if (uploadHook == null) return;

        chain(mAutoUpdateMethod, invocation -> {
            if (Boolean.TRUE.equals(duringAutoUpdate.get())) return invocation.proceed();
            duringAutoUpdate.set(true);
            try {
                return invocation.proceed();
            } finally {
                duringAutoUpdate.remove();
            }
        });
    }
}
