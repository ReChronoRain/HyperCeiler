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
import java.lang.reflect.Modifier

object DeviceShellCustomize : BaseHook() {
    private const val FETCHER = "com.miui.gallery.editor.photo.screen.shell.res.ShellResourceFetcher"

    override fun init() {
        val owner = findClassIfExists(FETCHER) ?: return
        // OS4 has both getResId() and getResId(String). Only the former is the
        // public entry point shared by preview, download and material lookup.
        val target = owner.getDeclaredMethod("getResId")
        if (!Modifier.isStatic(target.modifiers) || target.returnType != Long::class.javaPrimitiveType) return
        if (isMoreHyperOSVersion(4f)) {
            val resources = try {
                owner.getDeclaredField("sResIdMap").apply { isAccessible = true }
            } catch (failure: ReflectiveOperationException) {
                XposedLog.w(TAG, "No screenshot shell map, retaining stock shell", failure)
                return
            }
            if (!Modifier.isStatic(resources.modifiers) || !Map::class.java.isAssignableFrom(resources.type)) return
            target.createAfterHook { param ->
                if (param.hasThrowable || param.isSkipped) return@createAfterHook
                val key = PrefsBridge.getString("screenshot_device_customize", "").trim()
                if (key.isEmpty()) return@createAfterHook
                // The String overload prefers a cloud ID for the physical device
                // even when given a different key. Use the ROM's exact color key.
                val shells = resources.get(null) as? Map<*, *> ?: return@createAfterHook
                val id = shells[key] as? Long ?: return@createAfterHook
                if (id > 0) param.result = id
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
}
