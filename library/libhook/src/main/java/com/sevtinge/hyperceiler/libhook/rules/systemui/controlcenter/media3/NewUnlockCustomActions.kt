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
package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3

import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.beforeHookMethod
import java.lang.reflect.Field
import java.lang.reflect.Modifier

object NewUnlockCustomActions : BaseHook() {

    override fun init() {
        val modern = isMoreAndroidVersion(36)
        val callback = findClassIfExists(
            if (modern) {
                $$$"com.android.systemui.media.controls.domain.pipeline.MediaActionsKt$$ExternalSyntheticLambda0"
            } else {
                $$"com.android.systemui.media.controls.domain.pipeline.LegacyMediaDataManagerImpl$createActionsFromState$customActions$1"
            }
        ) ?: return
        val manager = findClassIfExists("com.miui.systemui.notification.NotificationSettingsManager")
            ?: (if (modern) null else findClassIfExists(
                "com.android.systemui.statusbar.notification.NotificationSettingsManager"
            )) ?: return
        val singleton = accessibleField(manager, "sINSTANCE")
            ?.takeIf { Modifier.isStatic(it.modifiers) } ?: return
        val cloud = listField(manager, "mHiddenCustomActionsList")
        val local = if (modern) listField(manager, "mHiddenCustomActionsListLocal") else null
        if (cloud == null && local == null) return

        callback.beforeHookMethod("invoke", Any::class.java) {
            // SystemUI can replace the singleton or reload either list between actions.
            val instance = singleton.get(null) ?: return@beforeHookMethod
            if (!manager.isInstance(instance)) return@beforeHookMethod
            cloud?.replaceIfNeeded(instance)
            local?.replaceIfNeeded(instance)
        }
    }

    private fun accessibleField(manager: Class<*>, name: String): Field? =
        runCatching { findFieldIfExists(manager, name)?.apply { isAccessible = true } }.getOrNull()

    private fun listField(manager: Class<*>, name: String): Field? =
        accessibleField(manager, name)?.takeIf {
            !Modifier.isStatic(it.modifiers) && List::class.java.isAssignableFrom(it.type) &&
                it.type.isAssignableFrom(ArrayList::class.java)
        }

    private fun Field.replaceIfNeeded(instance: Any) {
        try {
            // A list can be shared with another setting or be read-only. Never clear it in place.
            if ((get(instance) as? List<*>)?.isEmpty() != true) set(instance, ArrayList<Any>())
        } catch (_: IllegalAccessException) {
            // Some builds expose a read-only field. Leave the other field independent.
        }
    }
}
