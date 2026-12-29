// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Both OS4 visibility providers consult this filter after their own privacy checks. */
internal class KeyguardHistory private constructor(
    val filter: Method,
    private val notification: Field,
    private val shown: Field
) {
    // Never replace a visibility decision. Only clear the history bit the filter is about to read.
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
