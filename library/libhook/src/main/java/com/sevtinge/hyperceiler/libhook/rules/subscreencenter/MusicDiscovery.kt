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

import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.FieldUsingType
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Modifier

/** Only descriptors leave the bridge. MethodData and FieldData depend on a live native index. */
internal class MusicDiscovery(private val bridge: DexKitBridge) {
    fun discover(onRestoreFailure: (Throwable) -> Unit): Map<String, String> {
        val event = bridge.findMethod {
            matcher {
                usingStrings("unified.music:music_media", KEY_PACKAGE_NAME, "isPlaying")
                returnType(TYPE_VOID)
                paramCount(0)
            }
        }.filter { !Modifier.isStatic(it.modifiers) }.unique("top media handler")

        val registry = event.invokes.distinctBy { it.descriptor }.filter {
            Modifier.isStatic(it.modifiers) && it.returnTypeName == TYPE_BOOLEAN &&
                it.paramTypeNames == listOf(TYPE_STRING) && "unified.music" in it.usingStrings
        }.unique("music package predicate")

        // R8 may merge Runnable classes and erase both captured objects to Object.
        // At dispatch time only the actual Bundle is accepted, regardless of field order.
        val captures = event.reads(event.className, TYPE_BUNDLE, "java.lang.Object")
        check(captures.isNotEmpty()) { "No media event captures" }
        val callers = event.callers.filter { it.name == "run" && it.paramCount == 0 } +
            event.invokes.filter {
                it.returnTypeName == TYPE_BOOLEAN && it.paramTypeNames.firstOrNull() == TYPE_STRING &&
                    it.paramCount > 1 && it.invokes.any { call -> call.descriptor == registry.descriptor }
            }
        val result = mutableMapOf(
            "event" to event.descriptor,
            "captures" to captures.joinToString(" "),
            "registry" to registry.descriptor,
            "callers" to callers.map { it.descriptor }.distinct().joinToString(" "),
        )
        runCatching { restore(registry) }
            .onSuccess { result.putAll(it) }
            .onFailure(onRestoreFailure)
        // A missing settings page should not break the card hooks on other ROMs.
        bridge.findMethod {
            matcher {
                usingStrings("sub_screen_music_service_checkbox", "sub_screen_music_immersive_lyric_checkbox")
                paramCount(0)
                returnType(TYPE_VOID)
            }
        }.singleOrNull()?.let { result["settings"] = it.descriptor }
        return result
    }

    private fun restore(registry: MethodData): Map<String, String> {
        val method = registry.callers.distinctBy { it.descriptor }.filter {
            !Modifier.isStatic(it.modifiers) && it.paramCount == 1 && it.returnTypeName == TYPE_VOID &&
                "com.music.service" in it.usingStrings && KEY_PACKAGE_NAME in it.usingStrings
        }.unique("music switch handler")
        return mapOf(
            "restore" to method.descriptor,
            "service" to method.reads(method.paramTypeNames.single(), TYPE_STRING).unique("service key"),
            "cached" to method.reads(method.className, TYPE_BUNDLE).unique("cached media data"),
        )
    }

    private fun MethodData.reads(owner: String, vararg types: String) = usingFields
        .filter { it.usingType == FieldUsingType.Read }
        .map { it.field }
        .filter { it.className == owner && it.typeName in types && !Modifier.isStatic(it.modifiers) }
        .map { it.descriptor }
        .distinct()

    private fun <T> List<T>.unique(label: String): T {
        check(size == 1) { "Expected one $label, found $size" }
        return single()
    }

    private companion object {
        const val KEY_PACKAGE_NAME = "packageName"
        const val TYPE_VOID = "void"
        const val TYPE_BOOLEAN = "boolean"
        const val TYPE_STRING = "java.lang.String"
        const val TYPE_BUNDLE = "android.os.Bundle"
    }
}
