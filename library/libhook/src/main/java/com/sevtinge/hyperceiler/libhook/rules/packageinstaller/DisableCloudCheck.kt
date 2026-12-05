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
package com.sevtinge.hyperceiler.libhook.rules.packageinstaller

import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Method

object DisableCloudCheck : BaseHook() {

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        // 改动日志 (2026.12.06)：
        // 旧锚点逐条离线复算（packageinstaller 5.5.9.0.0-20261119 dump）：
        //   1) NoNetworkInstallBtn（usingStrings("install_btn") + usingNumbers(16)）1 命中，
        //      但命中的是安装准备页的 UI 刷新方法 w5.d0.y2(Lt5/s;)V，不是无网络安装按钮；
        //   2) NormalInstallBtn 的特征串 "getString(if (shouldUseU…e R.string.start_install)"
        //      是反编译源码被折叠后的显示文本（含省略号），全包 0 命中，.single() 抛
        //      NoResultException，整个 initDexKit() 失败，连云控取数拦截也一起被跳过
        //      （日志：No result found for query）；自 6fc71905d 引入起这段就从未生效；
        //   3) DisableCloudCheck_Fetch 旧 paramTypes 用空串占位第 2 参、并要求第 6 参是
        //      kotlin.coroutines.Continuation；本 ROM 的 R8 把续体重命名成 La8/f;，0 命中。
        // 本版取数实现拆成 e.c（5 参包装，new 空 HashMap 后转发）+ e.d（6 参真正取数），
        // 新锚点改为结构不变量：6 参 + 返回 Object + 方法体构造 CloudResult$Success(CloudParams)，
        // 在本 ROM dump 上恰好 1 命中（e.d）。二次确认弹窗那段 UI 补充同时删除。
        // 复算细节见 .tmp/dexlab/pi-DisableCloudCheck.md。
        fetchMethods
        return true
    }

    /**
     * 云控取数（suspend）方法。
     * 本 ROM 签名：com.miui.packageInstaller.e.d(Context, CallingPackage, int, ApkInfo, HashMap, Continuation)Object
     * 成功路径构造 CloudResult$Success(CloudParams)；e.c 只是它的 5 参包装，一并覆盖。
     */
    private val fetchMethods by lazy<List<Method>> {
        // key 加 5.5.9 版本后缀：旧 matcher 在 lists 缓存组里给 "DisableCloudCheck#DisableCloudCheck_Fetch"
        // 写过空列表，沿用同名 key 会直接命中旧负缓存、绕过新查询。
        optionalMemberList("DisableCloudCheck_Fetch_5.5.9") {
            it.findMethod {
                matcher {
                    paramCount = 6
                    returnType = Any::class.java.name
                    addInvoke("Lcom/miui/packageInstaller/model/CloudResult\$Success;-><init>(Lcom/miui/packageInstaller/model/CloudParams;)V")
                }
            }
        }
    }

    override fun init() {
        if (fetchMethods.isEmpty()) {
            XposedLog.w(TAG, getPackageName(), "cloud check fetch is absent in this ROM; skip")
            return
        }

        fetchMethods.forEach { method ->
            try {
                method.createHook {
                    replace { param ->
                        try {
                            val cloudParamsClass = findClass("com.miui.packageInstaller.model.CloudParams")
                            val cloudParamsInstance = cloudParamsClass.newInstance()

                            val successClass = findClass("com.miui.packageInstaller.model.CloudResult\$Success")
                            val successConstructor = successClass.getDeclaredConstructor(cloudParamsClass)

                            successConstructor.newInstance(cloudParamsInstance)
                        } catch (e: Exception) {
                            BaseHook.invokeOriginalMethod(
                                param.executable as Method,
                                param.thisObject,
                                param.args
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                // ignore
            }
        }
    }
}
