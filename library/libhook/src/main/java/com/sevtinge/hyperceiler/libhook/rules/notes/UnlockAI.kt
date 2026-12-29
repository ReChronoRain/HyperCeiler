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
package com.sevtinge.hyperceiler.libhook.rules.notes

import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object UnlockAI : BaseHook() {

    private fun target(owner: String, name: String): Method? = runCatching {
        findClassIfExists(owner)?.declaredMethods?.singleOrNull { it.name == name }
            ?.takeIf { it.returnType == Boolean::class.javaPrimitiveType &&
                !it.isSynthetic && !Modifier.isAbstract(it.modifiers) }
    }.getOrNull()

    override fun init() {
        val mode = PrefsBridge.getStringAsInt("notes_unlock_ai_mode", 0)
        if (mode !in 1..2) return

        // Notes 3.3.4.1 has neither of the original targets. Resolve both before
        // installing anything so an absent selected mode never disables the other.
        val old = target("com.miui.common.tool.RomUtils", "isSupportAi")
        val current = target("com.miui.notes.ai.utils.RomUtils", "isSupportAiText")
        if ((if (mode == 1) old else current) == null) {
            XposedLog.w(TAG, packageName, "Notes AI mode $mode unsupported, keeping native behavior")
            return
        }

        val oldHook = old?.createHook { returnConstant(mode == 1) }
        try {
            current?.createHook { returnConstant(mode == 2) }
        } catch (failure: Throwable) {
            try { oldHook?.unhook() } catch (rollback: Throwable) { failure.addSuppressed(rollback) }
            throw failure
        }
    }
}
