// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.battery

import android.os.Handler
import android.os.Message
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Private Handler callbacks are valid only for the fragment that posted the message. */
internal class ChargeInfoRefresh(handlerClass: Class<*>, countCandidates: List<Method>) {
    companion object {
        fun selectHandler(candidates: List<Class<*>>): Class<*>? = candidates.singleOrNull { candidate ->
            candidate.superclass == Handler::class.java && runCatching {
                val callback = candidate.getDeclaredMethod("handleMessage", Message::class.java)
                !Modifier.isStatic(callback.modifiers) && callback.returnType == Void.TYPE
            }.getOrDefault(false)
        }
    }

    private val fragmentRef = handlerClass.declaredFields.singleOrNull {
        !Modifier.isStatic(it.modifiers) && it.type == WeakReference::class.java
    }?.apply { isAccessible = true }

    private val chargeCount = countCandidates.singleOrNull {
        it.declaringClass == handlerClass && Modifier.isPrivate(it.modifiers) &&
            !Modifier.isStatic(it.modifiers) && !it.isSynthetic &&
            it.parameterCount == 0 && it.returnType == Void.TYPE
    }?.apply { isAccessible = true }

    fun isCurrent(handler: Any, fragment: Any): Boolean =
        (fragmentRef?.get(handler) as? WeakReference<*>)?.get() === fragment

    fun fillMissing(
        handler: Any,
        what: Int,
        value: Any?,
        showTemperature: (String) -> Unit,
        needsChargeCount: () -> Boolean
    ) {
        // Message 1 carries the formatter output (including ShowBatteryTemperatureNew).
        // Message 2 carries the health flag and must never overwrite a temperature.
        if (what != 1 || value !is String || value.isBlank()) return
        showTemperature(value)
        if (chargeCount != null && needsChargeCount()) chargeCount.invoke(handler)
    }
}
