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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.island

import android.os.Bundle
import android.view.View
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import com.sevtinge.hyperceiler.libhook.utils.hookapi.LazyClass.NewStrongToast
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import java.lang.reflect.Modifier

object HideStrongToast : BaseHook() {
    override fun init() {
        if (isMoreHyperOSVersion(4f)) {
            val listener = findClassIfExists(
                "com.android.systemui.devicenotification.listener.DeviceNotificationListenerImpl"
            )
            val method = listener?.let { StrongToastPolicy.receiver(it) }
            if (method != null) {
                method.createBeforeHook { param ->
                    if (!param.isSkipped && StrongToastPolicy.hide(param.args[1], param.args[2])) {
                        param.result = null
                    }
                }
                return
            }
        }

        // 保留旧系统独立提示视图。只处理当前视图，不在每次挂载后持续取消整棵视图树的绘制。
        val legacy = NewStrongToast ?: return
        legacy.findMethod { name("onAttachedToWindow") }.createAfterHook {
            (it.thisObject as? View)?.visibility = View.GONE
        }
    }
}

internal object StrongToastPolicy {
    // 两套澎湃系统 4 固件均在这里接收系统强提醒。下游分发函数还会处理充电和省电提示，不能整体拦截。
    fun receiver(type: Class<*>) = try {
        type.getDeclaredMethod(
            "setStatus", Int::class.javaPrimitiveType, String::class.java, Bundle::class.java
        ).takeIf { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) }
    } catch (_: NoSuchMethodException) {
        null
    }

    fun hide(action: Any?, extras: Any?): Boolean {
        if (action != "strong_toast_action" || extras !is Bundle) return false
        return try {
            // 目前只确认音量插件的灵动提示格式。其他来源、取消动作和旧版载荷保持系统原行为。
            extras.getString("notifyId") == "vol_island_notify" &&
                extras.getString("status_bar_strong_toast") == "show_custom_strong_toast" &&
                !extras.getString("island_param").isNullOrBlank()
        } catch (_: RuntimeException) {
            // 系统可能延迟解析其他进程发来的数据，读取失败时交回原接收器。
            false
        }
    }
}
