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
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui

import android.view.View
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import io.github.lingqiqi5211.ezhooktool.core.callMethodAs
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.replaceHookMethod as replaceMethod
import java.lang.reflect.Method

object HideCollpasedFootButton {
    fun initLoaderHook(classLoader: ClassLoader) {
        val dialog = loadClass("com.android.systemui.miui.volume.MiuiVolumeDialogView", classLoader)
        if (isMoreHyperOSVersion(4f)) {
            installCollapsedFooter(dialog)
            return
        }

        dialog.replaceMethod("updateFooterVisibility", Boolean::class.java) { param ->
            param.thisObjectOrNull?.let { thisObj ->
                val mRingerModeLayout = thisObj.getObjectFieldAs<View>("mRingerModeLayout")
                val mExpandButton = thisObj.getObjectFieldAs<View>("mExpandButton")
                val mExpanded = thisObj.callMethodAs<Boolean>("isExpanded")
                if (mExpanded) {
                    mRingerModeLayout.visibility = View.VISIBLE
                    mExpandButton.visibility = View.GONE
                } else {
                    mRingerModeLayout.visibility = View.GONE
                    mExpandButton.visibility = if (param.args[0] as Boolean) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private fun installCollapsedFooter(dialog: Class<*>) {
        val binding = VolumeFooterBinding.resolve(dialog, View::class.java) ?: return

        // 先由插件决定展开按钮和各音量通道的可见性，只隐藏折叠状态的底部控件。
        fun install(method: Method) {
            method.createAfterHook { param ->
                if (!param.hasThrowable && !param.isSkipped) {
                    hideCollapsedFooter(binding, param.thisObjectOrNull)
                }
            }
        }
        install(binding.update)
        // 重复打开已创建的面板时，插件会再次初始化铃声控件。
        binding.show?.let(::install)
    }

    private fun hideCollapsedFooter(binding: VolumeFooterBinding<View>, owner: Any?) {
        if (owner == null) return
        val footer = binding.collapsedFooter(owner) ?: return
        if (footer !== owner && footer.visibility == View.VISIBLE) footer.visibility = View.GONE
    }
}
