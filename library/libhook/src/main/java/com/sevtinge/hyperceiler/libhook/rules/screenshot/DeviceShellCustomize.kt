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

import android.os.Build
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import io.github.lingqiqi5211.ezhooktool.core.java.Fields
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Field
import java.lang.reflect.Modifier

object DeviceShellCustomize : BaseHook() {
    private const val FETCHER = "com.miui.gallery.editor.photo.screen.shell.res.ShellResourceFetcher"

    override fun init() {
        val owner = findClassIfExists(FETCHER) ?: return
        // 澎湃 OS 4 增加了同名重载，预览、下载和素材查找共用无参入口。
        val target = owner.getDeclaredMethod("getResId")
        if (!Modifier.isStatic(target.modifiers) || target.returnType != Long::class.javaPrimitiveType) return
        if (isMoreHyperOSVersion(4f)) {
            val resources = shellResources(owner) ?: return
            target.createAfterHook { param ->
                if (!param.hasThrowable && !param.isSkipped) {
                    selectedShellId(resources)?.let { param.result = it }
                }
            }
            return
        }

        val device = Build.DEVICE
        val selected = PrefsBridge.getString("screenshot_device_customize", "")
        target.createHook {
            before { Fields.setStaticObjectField(findClass("android.os.Build"), "DEVICE", selected) }
            after { Fields.setStaticObjectField(findClass("android.os.Build"), "DEVICE", device) }
        }
    }

    private fun shellResources(owner: Class<*>): Field? {
        val field = try {
            owner.getDeclaredField("sResIdMap").apply { isAccessible = true }
        } catch (failure: ReflectiveOperationException) {
            XposedLog.w(TAG, "未找到截屏外壳资源表，沿用系统外壳", failure)
            return null
        }
        return field.takeIf { Modifier.isStatic(it.modifiers) && Map::class.java.isAssignableFrom(it.type) }
    }

    private fun selectedShellId(resources: Field): Long? {
        val key = PrefsBridge.getString("screenshot_device_customize", "").trim()
        if (key.isEmpty()) return null
        // 带参重载仍会优先返回本机的云端编号，按系统资源表中的机型和颜色键精确取值。
        val shells = resources.get(null) as? Map<*, *> ?: return null
        return (shells[key] as? Long)?.takeIf { it > 0 }
    }
}
