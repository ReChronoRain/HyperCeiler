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
package com.sevtinge.hyperceiler.libhook.rules.screenshot

import android.os.Handler
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
import java.lang.ref.WeakReference
import java.lang.reflect.Field

/**
 * 解除连续截屏的间隔限制。
 *
 * `TakeScreenshotService` 在收到新的截图请求时，会先检查自己的「进入动画播放中」标记：
 * 上一张截图的预览动画没结束时，新请求会被 **直接丢弃**（实测该窗口约 1.1 秒，
 * 而真正抓图只要 9ms）。所以快速连按时会丢帧，而不是变慢。
 *
 * 这里在请求进入 handler 的第一时间把处于 busy 状态的布尔标记清掉，让请求正常继续。
 * 标记名在各版本被混淆，因此不按名字取，而是处理「当前为 true 的布尔字段」。
 * 仅在 `com.miui.screenshot` 内生效，未命中目标类时整条规则不做事。
 */
object UnlockScreenshotCaptureInterval : BaseHook() {

    private const val SERVICE_CLASS = "com.miui.screenshot.TakeScreenshotService"

    private var serviceRef: WeakReference<Any>? = null
    private var booleanFields: List<Field> = emptyList()

    override fun init() {
        val serviceClass = findClassIfExists(SERVICE_CLASS) ?: run {
            XposedLog.w(TAG, packageName, "$SERVICE_CLASS not found, skip")
            return
        }

        booleanFields = serviceClass.declaredFields
            .filter { it.type == Boolean::class.javaPrimitiveType }
            .onEach { it.isAccessible = true }

        if (booleanFields.isEmpty()) {
            XposedLog.w(TAG, packageName, "no state flag found, skip")
            return
        }

        // handler 是静态内部类，拿不到外部实例，所以先在 onCreate 里把 Service 实例存下来
        hookAllMethods(serviceClass, "onCreate", object : IMethodHook {
            override fun after(param: HookParam) {
                serviceRef = WeakReference(param.thisObject)
            }
        })

        serviceClass.declaredClasses
            .filter { Handler::class.java.isAssignableFrom(it) }
            .forEach { handlerClass ->
                hookAllMethods(handlerClass, "handleMessage", object : IMethodHook {
                    override fun before(param: HookParam) = releaseBusyState()
                })
            }
    }

    private fun releaseBusyState() {
        val service = serviceRef?.get() ?: return
        booleanFields.forEach { field ->
            runCatching {
                if (field.getBoolean(service)) {
                    field.setBoolean(service, false)
                    XposedLog.d(TAG, packageName, "busy flag cleared: ${field.name}")
                }
            }
        }
    }
}
