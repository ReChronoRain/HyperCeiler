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
package com.sevtinge.hyperceiler.libhook.rules.voiceassist

import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

object UnlockScreenTransBlacklist : BaseHook() {
    private const val SERVICE_CLASS = "com.xiaomi.voiceassist.ScreenTranslationService"
    private const val ANCHOR_PACKAGE = "com.tencent.mm"

    override fun init() {
        val serviceClass = runCatching {
            Class.forName(SERVICE_CLASS, false, classLoader)
        }.getOrNull() ?: return

        val lock = Any()
        var scanned = false
        val blacklistFields = ArrayList<Field>(2)

        fun writeStaticField(field: Field, value: Any): Boolean {
            val directOk = runCatching {
                field.isAccessible = true
                field.set(null, value)
                true
            }.getOrDefault(false)
            if (directOk) return true

            return runCatching {
                val unsafeClass = Class.forName("sun.misc.Unsafe")
                val unsafeField = unsafeClass.getDeclaredField("theUnsafe").apply {
                    isAccessible = true
                }
                val unsafe = unsafeField.get(null)
                val baseMethod = unsafeClass.getMethod("staticFieldBase", Field::class.java)
                val offsetMethod = unsafeClass.getMethod("staticFieldOffset", Field::class.java)
                val putObjectMethod = unsafeClass.getMethod(
                    "putObject",
                    Any::class.java,
                    Long::class.javaPrimitiveType,
                    Any::class.java
                )
                val base = baseMethod.invoke(unsafe, field)
                val offset = offsetMethod.invoke(unsafe, field) as Long
                putObjectMethod.invoke(unsafe, base, offset, value)
                true
            }.getOrDefault(false)
        }

        fun clearBlacklist() {
            synchronized(lock) {
                if (!scanned) {
                    scanned = true
                    for (field in serviceClass.declaredFields) {
                        if (!Modifier.isStatic(field.modifiers)) continue
                        if (!Set::class.java.isAssignableFrom(field.type)) continue
                        val current = runCatching {
                            field.isAccessible = true
                            field.get(null) as? Set<*>
                        }.getOrNull() ?: continue
                        if (current.contains(ANCHOR_PACKAGE)) {
                            blacklistFields.add(field)
                            val originalSnapshot = LinkedHashSet(current)
                            registerHotReloadCleanup {
                                if (!writeStaticField(field, originalSnapshot)) {
                                    runCatching {
                                        @Suppress("UNCHECKED_CAST")
                                        val mutable = field.get(null) as? MutableSet<Any?>
                                        mutable?.addAll(originalSnapshot)
                                    }
                                }
                            }
                        }
                    }
                }

                for (field in blacklistFields) {
                    val current = runCatching { field.get(null) as? Set<*> }.getOrNull()
                    if (current == null || current.isEmpty()) continue
                    val emptySet = ConcurrentHashMap.newKeySet<String>()
                    if (!writeStaticField(field, emptySet)) {
                        runCatching {
                            (current as? MutableSet<*>)?.clear()
                        }.onFailure {
                            XposedLog.w(TAG, lpparam.packageName, "Failed to clear screen translation blacklist field ${field.name}: ${it.message}")
                        }
                    }
                }
            }
        }

        var hookedAny = false
        for (method in serviceClass.declaredMethods) {
            when {
                method.name == "onCreate" && method.parameterCount == 0 -> {
                    method.createHook {
                        after { clearBlacklist() }
                    }
                    hookedAny = true
                }

                method.name == "onStartCommand" && method.parameterCount == 3 -> {
                    method.createHook {
                        before { clearBlacklist() }
                    }
                    hookedAny = true
                }

                method.name == "onBind" && method.parameterCount == 1 -> {
                    method.createHook {
                        before { clearBlacklist() }
                    }
                    hookedAny = true
                }
            }
        }

        if (!hookedAny) {
            clearBlacklist()
        }
    }
}
