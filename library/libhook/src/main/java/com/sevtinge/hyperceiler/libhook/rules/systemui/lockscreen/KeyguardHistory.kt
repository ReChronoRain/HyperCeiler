// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** OS4 两个通知展示入口在各自的隐私检查之后都会调用该过滤器。 */
internal class KeyguardHistory private constructor(
    val filter: Method,
    private val notification: Field,
    private val shown: Field
) {
    // 仅重置已展示记录，仍由系统决定能否在锁屏显示。
    fun clearIfShown(entry: Any?): Boolean {
        if (entry == null) return false
        val current = notification.get(entry) ?: return false
        if (!shown.getBoolean(current)) return false
        shown.setBoolean(current, false)
        return true
    }

    companion object {
        fun resolve(controller: Class<*>, entry: Class<*>): KeyguardHistory? {
            val filter = controller.getDeclaredMethod("forceHideOnKeyguard", entry)
            if (!Modifier.isStatic(filter.modifiers) || filter.returnType != Boolean::class.javaPrimitiveType) {
                return null
            }
            val notification = entry.getDeclaredField("mSbn")
            if (Modifier.isStatic(notification.modifiers)) return null
            val shown = notification.type.getDeclaredField("mHasShownAfterUnlock")
            if (Modifier.isStatic(shown.modifiers) || Modifier.isFinal(shown.modifiers) ||
                shown.type != Boolean::class.javaPrimitiveType
            ) return null

            notification.isAccessible = true
            shown.isAccessible = true
            return KeyguardHistory(filter, notification, shown)
        }
    }
}
