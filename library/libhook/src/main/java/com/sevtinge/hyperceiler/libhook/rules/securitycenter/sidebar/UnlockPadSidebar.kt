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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar

import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

/** Unlocks the global floating app sidebar on tablet builds. */
object UnlockPadSidebar : BaseHook() {
    override fun useDexKit() = true

    private lateinit var isSupportDockMethod: Method

    override fun initDexKit(): Boolean {
        isSupportDockMethod = requiredMember("isSupportDock") {
            it.findMethod {
                matcher {
                    returnType = "boolean"
                    paramTypes = listOf("boolean")
                    addUsingString("DockFeature", StringMatchType.Equals)
                    addUsingString("isSupportDock: isSupportFreeform=", StringMatchType.Contains)
                }
            }.single()
        }
        return true
    }

    override fun init() {
        isSupportDockMethod.createHook {
            returnConstant(true)
        }
    }
}
