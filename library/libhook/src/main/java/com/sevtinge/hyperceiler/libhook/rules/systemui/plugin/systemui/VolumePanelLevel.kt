// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui

import java.lang.reflect.Method

/** OS4 has a separate volume panel and control-center slider. Resolve the panel's Kotlin getters once. */
internal class VolumePanelLevel private constructor(
    private val activeColumn: Method,
    private val stream: Method,
    private val state: Method
) {
    fun active(panel: Any): Any? = activeColumn.invoke(panel)

    fun percent(column: Any, boost: Boolean, progress: Int? = null, max: Int = 0): Int? {
        val channel = stream.invoke(column) as? Int ?: return null
        if (channel < 0 || channel == 10) return null
        val ss = state.invoke(column) ?: return null
        val upper = maximum.getInt(ss)
        if (upper <= 0) return null
        val lower = minimum.getInt(ss).coerceIn(0, upper)
        val level = when {
            progress == null -> current.getInt(ss)
            max <= 0 -> return null
            progress <= 0 -> 0
            progress >= max -> upper
            else -> (progress.toLong() * (upper - 1) / max).toInt() + 1
        }.coerceIn(lower, upper)
        val value = (level * 100L / upper).toInt()
        return if (boost && channel == 3 && value == 100) 200 else value
    }

    private val current = state.returnType.getField("level")
    private val minimum = state.returnType.getField("levelMin")
    private val maximum = state.returnType.getField("levelMax")

    companion object {
        fun resolve(controller: Class<*>): VolumePanelLevel? = runCatching {
            val active = controller.getMethod("getActiveColumn")
            val type = active.returnType
            val channel = type.getMethod("getStream")
            val state = type.getMethod("getSs")
            check(channel.returnType == Int::class.javaPrimitiveType)
            VolumePanelLevel(active, channel, state).also {
                check(listOf(it.current, it.minimum, it.maximum).all { field ->
                    field.type == Int::class.javaPrimitiveType
                })
            }
        }.getOrNull()
    }
}
