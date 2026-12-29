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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all

import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.beforeHookConstructor
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull

object SwapWiFiAndMobileNetwork : BaseHook() {
    val mSignalIcons by lazy {
        if (isHyperOSVersion(3f)) {
            arrayOf("wifi", "demo_wifi", "mobile", "demo_mobile", "no_sim")
        } else {
            arrayOf("hotspot", "slave_wifi", "wifi", "demo_wifi", "no_sim", "mobile", "demo_mobile", "airplane")
        }
    }

    override fun init() {
        if (isMoreHyperOSVersion(4f)) {
            // OS4 constructs the list inside this factory; the String[] constructor
            // no longer exists. Reorder the original Slot objects before consumers bind.
            loadClass("com.android.systemui.statusbar.dagger.CentralSurfacesDependenciesModule_ProvideStatusBarIconListFactory")
                .findMethod { name("provideStatusBarIconList") }
                .createAfterHook { param ->
                    reorderOS4Slots(param.result)
                }
            return
        }
        val statusBarIconListClass =
            loadClass("com.android.systemui.statusbar.phone.ui.StatusBarIconList")

        statusBarIconListClass
            .beforeHookConstructor(Array<String>::class.java) { param ->
                val isRightController =
                    "StatusBarIconList" == param.thisObject.javaClass.simpleName
                val allStatusIcons: ArrayList<Any?> = ArrayList((param.args[0] as Array<*>).toList())
                if (isRightController) {
                    var startIndex = allStatusIcons.indexOf("mobile")
                    val endIndex = allStatusIcons.indexOf("demo_wifi") + 1
                    val removedIcons = allStatusIcons.subList(startIndex, endIndex)
                    val mSignalRelatedIcons = ArrayList(listOf(*mSignalIcons))

                    removedIcons.clear()
                    startIndex = if (isHyperOSVersion(3f)) {
                        maxOf(allStatusIcons.indexOf("network_speed"), allStatusIcons.indexOf("hd"))
                    } else {
                        allStatusIcons.indexOf("hd")
                    }
                    allStatusIcons.addAll(startIndex + 1, mSignalRelatedIcons)
                    param.args[0] = allStatusIcons.map { it as String }.toTypedArray()
                }
            }
    }

    private fun reorderOS4Slots(result: Any?) {
        val slots = result?.getObjectFieldOrNull("mSlots") as? ArrayList<*>
            ?: return
        SignalSlotOrderOS4.reorder(slots) { it?.getObjectFieldOrNull("mName") as? String }
    }
}
