// SPDX-License-Identifier: AGPL-3.0-or-later
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui

import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 每个插件加载器只解析一次，展开状态可能由父类提供。 */
internal class VolumeFooterBinding<V : Any> private constructor(
    val update: Method,
    val show: Method?,
    private val expanded: Method,
    private val readFooter: (Any) -> V?
) {
    fun collapsedFooter(dialog: Any): V? = runCatching {
        if (expanded.invoke(dialog) == false) readFooter(dialog) else null
    }.getOrNull()

    companion object {
        fun <V : Any> resolve(type: Class<*>, view: Class<V>): VolumeFooterBinding<V>? {
            fun instance(name: String, vararg params: Class<*>): Method? {
                val method = runCatching { type.getDeclaredMethod(name, *params) }.getOrNull()
                    ?: runCatching { type.getMethod(name, *params) }.getOrNull()
                    ?: return null
                if (Modifier.isStatic(method.modifiers)) return null
                method.isAccessible = true
                return method
            }

            val update = instance("updateFooterVisibility", java.lang.Boolean.TYPE)
                ?.takeIf { it.returnType == Void.TYPE && it.declaringClass == type } ?: return null
            val expanded = instance("isExpanded")
                ?.takeIf { it.returnType == java.lang.Boolean.TYPE } ?: return null
            val show = instance("showH", Runnable::class.java)
                ?.takeIf { it.returnType == Void.TYPE && it.declaringClass == type }
            val getter = instance("getRingerModeLayout")?.takeIf { view.isAssignableFrom(it.returnType) }
            if (getter != null) {
                return VolumeFooterBinding(update, show, expanded) { view.cast(getter.invoke(it)) }
            }

            // 部分插件只提供布局字段，不提供取值方法。
            val field = runCatching { type.getDeclaredField("mRingerModeLayout") }.getOrNull()
                ?.takeIf { !Modifier.isStatic(it.modifiers) && view.isAssignableFrom(it.type) } ?: return null
            field.isAccessible = true
            return VolumeFooterBinding(update, show, expanded) { view.cast(field.get(it)) }
        }
    }
}
