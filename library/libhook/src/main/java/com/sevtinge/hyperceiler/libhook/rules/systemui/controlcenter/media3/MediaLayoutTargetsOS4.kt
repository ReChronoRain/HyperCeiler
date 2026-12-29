/*
 * This file is part of HyperCeiler, licensed under AGPL-3.0-or-later.
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 */
package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3

import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** DEX names can acquire different numeric suffixes in different SystemUI builds. */
internal object MediaLayoutTargetsOS4 {
    private fun named(method: Method, stem: String): Boolean {
        if (method.returnType != Void.TYPE || Modifier.isStatic(method.modifiers)) return false
        if (method.name == stem) return true
        val prefix = stem + '$'
        return method.name.startsWith(prefix) && method.name.removePrefix(prefix).toIntOrNull() != null
    }

    fun holderUpdate(owner: Class<*>, island: Boolean): Method? {
        val candidates = owner.declaredMethods.filter { it.parameterCount == 0 }
        if (!island) return candidates.singleOrNull { named(it, "updateLayout") }
        val resets = candidates.filter { named(it, "resetPlayerHolder") }
        if (resets.isNotEmpty()) return resets.singleOrNull()
        return candidates.singleOrNull { named(it, "reInflateView") }
    }

    fun buttonBinder(
        owner: Class<*>, name: String, button: Class<*>, action: Class<*>, animation: Class<*>?
    ): Method? {
        val types = if (animation == null) arrayOf(button, action) else arrayOf(button, action, animation)
        return owner.declaredMethods.singleOrNull { named(it, name) && it.parameterTypes.contentEquals(types) }
    }

    const val DEFAULT = 140

    data class Sizes(val main: Int, val custom: Int) {
        fun size(isMain: Boolean): Int {
            val value = if (isMain) main else custom
            return if (value in 50..200) value else DEFAULT
        }

        val changed: Boolean get() = size(true) != DEFAULT || size(false) != DEFAULT
    }
}
