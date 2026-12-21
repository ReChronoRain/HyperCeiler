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
package com.sevtinge.hyperceiler.libhook.rules.subscreencenter

import android.os.Bundle
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Modifier

/** Resolve descriptor strings against the current host loader, including on cache hits. */
internal class MusicTargets(
    private val loader: ClassLoader,
    private val names: Map<String, String>,
) {
    private fun method(descriptor: String) = DexMethod(descriptor).getMethodInstance(loader)
    private fun field(descriptor: String) = DexField(descriptor).getFieldInstance(loader).apply {
        check(!Modifier.isStatic(modifiers))
        isAccessible = true
    }

    val settings get() = names["settings"]?.let(::method)

    val event = method(names.getValue("event")).also {
        check(!Modifier.isStatic(it.modifiers) && it.parameterCount == 0 && it.returnType == Void.TYPE)
    }
    val registry = method(names.getValue("registry")).also {
        check(
            Modifier.isStatic(it.modifiers) && it.returnType == java.lang.Boolean.TYPE &&
                it.parameterTypes.contentEquals(arrayOf(String::class.java)),
        )
    }

    fun stockPlayers(): Set<String> {
        val getter = registry.declaringClass.declaredMethods.single {
            Modifier.isStatic(it.modifiers) && it.parameterCount == 0 && Set::class.java.isAssignableFrom(it.returnType)
        }
        getter.isAccessible = true
        return (getter.invoke(null) as Set<*>).filterIsInstance<String>().toSet()
    }

    private val captures = names.getValue("captures").split(' ').map { descriptor ->
        field(descriptor).also {
            check(it.declaringClass == event.declaringClass && it.type.isAssignableFrom(Bundle::class.java))
        }
    }
    val callers = names.getValue("callers").split(' ').filter { it.isNotEmpty() }.map { { method(it) } }

    fun eventData(receiver: Any?) = captures.mapNotNull { it.get(receiver) as? Bundle }.singleOrNull()

    inner class Restore {
        val handler = method(names.getValue("restore")).also {
            check(!Modifier.isStatic(it.modifiers) && it.parameterCount == 1 && it.returnType == Void.TYPE)
        }
        val service = field(names.getValue("service")).also {
            check(it.declaringClass == handler.parameterTypes.single() && it.type == String::class.java)
        }
        val cached = field(names.getValue("cached")).also {
            check(it.declaringClass == handler.declaringClass && it.type == Bundle::class.java)
        }
    }
}
