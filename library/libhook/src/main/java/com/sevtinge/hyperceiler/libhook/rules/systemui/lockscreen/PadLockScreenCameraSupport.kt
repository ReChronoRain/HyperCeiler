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
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.provider.MediaStore
import com.sevtinge.hyperceiler.common.log.XposedLog
import io.github.lingqiqi5211.ezhooktool.core.callMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.callStaticMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getBooleanFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull

/** Helper routines for fallback camera entities and SystemUI state checks on tablets. */
internal object PadLockScreenCameraSupport {
    const val CAMERA_PACKAGE = "com.android.camera"
    const val CAMERA_TAG = "CAMERA_CAPTURE"
    private const val DRAWABLE_TYPE = "drawable"
    private const val SYSTEMUI_PACKAGE = "com.android.systemui"

    fun shouldShowShortcutContentView(controller: Any): Boolean {
        val isDefaultTheme = controller.getBooleanFieldOrNull("isDefaultTheme") ?: false
        val keyguardUpdateMonitor = getLazyValue(controller, "keyguardUpdateMonitor\$delegate")
        val deviceProvisioned =
            keyguardUpdateMonitor?.getBooleanFieldOrNull("mDeviceProvisioned") ?: true
        val superSaveController = getLazyValue(controller, "superSaveModeController\$delegate")
        val superSaveActive = (superSaveController?.callMethodOrNull("isActive") as? Boolean) ?: false
        if (!isDefaultTheme || !deviceProvisioned || superSaveActive) return false

        val userId = getCurrentUserId()
        val userManager = keyguardUpdateMonitor?.getObjectFieldOrNull("mUserManager")
        val userUnlocked =
            (userManager?.callMethodOrNull("isUserUnlocked", userId) as? Boolean) ?: true
        val deviceProvisionedController =
            getLazyValue(controller, "deviceProvisionedController\$delegate")
        val userSetup =
            (deviceProvisionedController?.callMethodOrNull("isUserSetup", userId) as? Boolean)
                ?: true
        return userUnlocked && userSetup
    }

    fun isShortcutEntityUsable(entity: Any?): Boolean {
        if (entity == null) return false
        val emptyOrUnknown = (entity.callMethodOrNull("isEmptyOrUnknown") as? Boolean) ?: true
        return !emptyOrUnknown && entity.callMethodOrNull("getDrawableWithAvailable") != null
    }

    fun buildFallbackCameraEntity(
        context: Context,
        shortcutEntityClass: Class<*>?,
        tag: String,
        pkgName: String
    ): Any? {
        val target = resolveCameraIntentTarget(context)
        val drawable = loadSystemUiCameraDrawable(context)
        if (shortcutEntityClass == null || target == null || drawable == null) return null
        return runCatching {
            val (cameraPkg, action) = target
            val label = resolveCameraLabel(context)
            val ctor = shortcutEntityClass.getDeclaredConstructor(
                Int::class.javaPrimitiveType,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                String::class.java,
                Boolean::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
                String::class.java,
                String::class.java,
                Drawable::class.java,
                Boolean::class.javaPrimitiveType
            )
            ctor.isAccessible = true
            ctor.newInstance(
                0, cameraPkg, null, action, null, null, CAMERA_TAG, null, cameraPkg,
                true, false, label, label, drawable, true
            )
        }.onFailure {
            XposedLog.w(tag, pkgName, "Failed to build fallback camera shortcut", it)
        }.getOrNull()
    }

    private fun resolveCameraIntentTarget(context: Context): Pair<String, String>? {
        val pm = context.packageManager
        val actions = arrayOf(
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE,
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
        )
        for (action in actions) {
            val explicit = Intent(action).setPackage(CAMERA_PACKAGE)
            if (pm.resolveActivity(explicit, PackageManager.MATCH_DEFAULT_ONLY) != null) {
                return CAMERA_PACKAGE to action
            }
        }
        return actions.firstNotNullOfOrNull { action ->
            val pkg = pm.resolveActivity(Intent(action), PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo?.packageName
            if (!pkg.isNullOrEmpty()) pkg to action else null
        }
    }

    fun loadSystemUiCameraDrawable(context: Context): Drawable? {
        val res = context.resources
        return arrayOf("camera_icon", "ic_camera").firstNotNullOfOrNull { name ->
            val id = res.getIdentifier(name, DRAWABLE_TYPE, SYSTEMUI_PACKAGE)
            if (id != 0) runCatching { res.getDrawable(id, context.theme) }.getOrNull() else null
        }
    }

    fun resolveCameraLabel(context: Context): String = runCatching {
        val pm = context.packageManager
        val appInfo = pm.getApplicationInfo(CAMERA_PACKAGE, 0)
        pm.getApplicationLabel(appInfo).toString()
    }.getOrDefault("Camera")

    fun getLazyValue(target: Any, fieldName: String): Any? =
        target.getObjectFieldOrNull(fieldName)?.callMethodOrNull("getValue")

    fun getCurrentUserId(): Int = runCatching {
        val userUtils = loadClassOrNull("com.miui.systemui.utils.UserUtils")
        (userUtils?.callStaticMethod("getCurrentUserId") as? Int) ?: 0
    }.getOrDefault(0)

    fun isSafemodeLevel(): Boolean = runCatching {
        val depClass = loadClassOrNull("com.miui.systemui.safemode.dagger.SafemodeDependency")
        val ctrlClass = loadClassOrNull("com.miui.systemui.safemode.SafemodeController")
        val ctrl = if (depClass != null && ctrlClass != null) {
            depClass.callStaticMethod("get", ctrlClass)
        } else {
            null
        }
        (ctrl?.callMethodOrNull("isSafemodeLevel") as? Boolean) ?: false
    }.getOrDefault(false)

    fun defaultReturnValue(returnType: Class<*>): Any? = when (returnType) {
        Boolean::class.javaPrimitiveType -> false
        Int::class.javaPrimitiveType -> 0
        Long::class.javaPrimitiveType -> 0L
        Float::class.javaPrimitiveType -> 0f
        Double::class.javaPrimitiveType -> 0.0
        Byte::class.javaPrimitiveType -> 0.toByte()
        Short::class.javaPrimitiveType -> 0.toShort()
        Char::class.javaPrimitiveType -> '\u0000'
        else -> null
    }
}
