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
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

/** Unlocks legacy and AI Text features in Notes across legacy and obfuscated OS4 builds. */
object UnlockAI : BaseHook() {
    private const val OLD_ROM_UTILS = "com.miui.common.tool.RomUtils"
    private const val NEW_ROM_UTILS = "com.miui.notes.ai.utils.RomUtils"
    private const val AI_TEXT_MARKER = "isSupportAiText context is null, return false"

    private var aiTextMethod: Method? = null

    private val mode by lazy {
        PrefsBridge.getStringAsInt("notes_unlock_ai_mode", 0)
    }

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        if (findClassIfExists(NEW_ROM_UTILS) != null) {
            return true
        }
        aiTextMethod = optionalMember("isSupportAiText") { bridge ->
            bridge.findMethod {
                matcher {
                    returnType = "boolean"
                    paramTypes("android.content.Context")
                    addUsingString(AI_TEXT_MARKER, StringMatchType.Contains)
                }
            }.singleOrNull()
        }
        return true
    }

    override fun init() {
        hookOldAi()
        hookNewAiText()
    }

    private fun hookOldAi() {
        val oldClass = findClassIfExists(OLD_ROM_UTILS) ?: return
        runCatching {
            oldClass.findMethod { name("isSupportAi") }
                .createHook {
                    returnConstant(mode == 1)
                }
        }.onFailure {
            XposedLog.i(TAG, lpparam.packageName, "old ai method unavailable")
        }
    }

    private fun hookNewAiText() {
        val newClass = findClassIfExists(NEW_ROM_UTILS)
        val target = newClass?.let { clazz ->
            runCatching { clazz.findMethod { name("isSupportAiText") } }.getOrNull()
        } ?: aiTextMethod
        if (target == null) {
            XposedLog.i(TAG, lpparam.packageName, "ai text method unavailable; skipping")
            return
        }
        target.createHook {
            returnConstant(mode == 2)
        }
    }
}
