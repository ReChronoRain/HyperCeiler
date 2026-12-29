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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all

import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Modifier

object HideVoWiFiIcon : BaseHook() {
    override fun init() {
        val wifi = PrefsBridge.getBoolean("system_ui_status_bar_icon_vowifi")
        val volte = PrefsBridge.getBoolean("system_ui_status_bar_icon_volte")
        if (!wifi && !volte) return
        val config = findClassIfExists($$"com.miui.interfaces.IOperatorCustomizedPolicy$OperatorConfig") ?: return
        val flags = config.declaredFields.filter {
            it.type == Boolean::class.javaPrimitiveType && !Modifier.isStatic(it.modifiers) &&
                ((wifi && it.name == "hideVowifi") || (volte && it.name == "hideVolte"))
        }.onEach { it.isAccessible = true }
        if (flags.isEmpty()) return

        fun suppress(value: Any?) {
            if (value?.javaClass == config) flags.forEach { it.setBoolean(value, true) }
        }

        val constructor = config.constructors.firstOrNull()
        if (constructor != null) {
            constructor.createHook {
                after { if (!it.hasThrowable && !it.isSkipped) suppress(it.thisObject) }
            }
            return
        }
        // OS4 builds this SystemUI-only display config inline and then assigns its fields.
        val policy = findClassIfExists("com.android.systemui.MiuiOperatorCustomizedPolicy") ?: return
        val producer = policy.declaredMethods.singleOrNull {
            it.name == "getMiuiOperatorConfig" && !Modifier.isStatic(it.modifiers) &&
                it.parameterCount == 1 && it.parameterTypes[0] == Int::class.javaPrimitiveType &&
                it.returnType == config
        } ?: return
        producer.createHook {
            after { if (!it.hasThrowable && !it.isSkipped) suppress(it.result) }
        }
    }
}
