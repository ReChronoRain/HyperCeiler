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
package com.sevtinge.hyperceiler.libhook.rules.systemui.other

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.common.utils.prefs.PrefType
import com.sevtinge.hyperceiler.common.utils.prefs.PrefsChangeObserver
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.hookAllConstructors
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.hookAllMethods
import java.lang.ref.WeakReference

/** Overrides Monet seed color and native ThemeStyle on SystemUI ThemeOverlayController. */
class MonetThemeOverlay : BaseHook() {
    private var mContext: Context? = null
    private var mControllerRef: WeakReference<Any>? = null
    private var mObserversRegistered = false

    override fun init() {
        val controllerClass = findClassIfExists(CLASS_THEME_OVERLAY_CONTROLLER)
        if (controllerClass == null) {
            XposedLog.e(TAG, packageName, "Target class not found: $CLASS_THEME_OVERLAY_CONTROLLER")
            return
        }
        controllerClass.hookAllConstructors {
            before { param ->
                val context = param.args.firstOrNull() as? Context
                if (context != null) {
                    mContext = context
                }
            }
        }
        controllerClass.hookAllMethods(METHOD_CREATE_OVERLAYS) {
            before { param ->
                handleCreateOverlays(param)
            }
        }
    }

    private fun handleCreateOverlays(param: HookParam) {
        val controller = param.thisObject
        mControllerRef = WeakReference(controller)
        val hasCustomColor = PrefsBridge.getBoolean(PREF_CUSTOM_ENABLE)
        if (hasCustomColor && param.args.isNotEmpty()) {
            param.args[0] = PrefsBridge.getInt(PREF_CUSTOM_COLOR, -1)
        }
        applyThemeStyleOverride(controller)
        ensureObserversRegistered()
    }

    private fun applyThemeStyleOverride(controller: Any) {
        val rawStyle: String? = PrefsBridge.getString(PREF_THEME_STYLE, STYLE_SYSTEM)
        val styleName = rawStyle ?: STYLE_SYSTEM
        if (styleName.isBlank() || styleName == STYLE_SYSTEM) {
            return
        }
        val field = findFieldIfExists(controller.javaClass, FIELD_THEME_STYLE) ?: return
        val resolved = resolveStyleValue(field.type, styleName) ?: return
        setObjectField(controller, FIELD_THEME_STYLE, resolved)
    }

    private fun resolveStyleValue(fieldType: Class<*>, styleName: String): Any? {
        if (fieldType == Int::class.javaPrimitiveType) {
            val isMonochromeAllowed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            if (styleName == STYLE_MONOCHROMATIC && !isMonochromeAllowed) {
                return null
            }
            return SUPPORTED_INT_STYLES[styleName]
        }
        if (fieldType.isEnum) {
            val constants = fieldType.enumConstants ?: return null
            return constants.firstOrNull { (it as Enum<*>).name == styleName }
        }
        return null
    }

    private fun ensureObserversRegistered() {
        val context = mContext ?: return
        if (mObserversRegistered) {
            return
        }
        mObserversRegistered = true
        val handler = Handler(context.mainLooper)
        PrefsChangeObserver(
            context,
            handler,
            true,
            PrefType.Integer,
            PREF_CUSTOM_COLOR_KEY,
            -1
        )
        object : PrefsChangeObserver(
            context,
            handler,
            true,
            PrefType.String,
            PREF_THEME_STYLE_KEY,
            STYLE_SYSTEM
        ) {
            override fun onChange(type: PrefType, uri: Uri?, name: String, def: Any?) {
                val controller = mControllerRef?.get() ?: return
                runCatching { controller.callMethod(METHOD_REEVALUATE, true) }
            }
        }
    }

    /** Preference keys and confirmed native ThemeStyle values for Monet overrides. */
    companion object {
        const val PREF_CUSTOM_ENABLE = "system_ui_monet_overlay_custom"
        const val PREF_CUSTOM_COLOR = "system_ui_monet_overlay_custom_color"
        const val PREF_CUSTOM_COLOR_KEY = "prefs_key_system_ui_monet_overlay_custom_color"
        const val PREF_THEME_STYLE = "system_ui_monet_theme_style"
        const val PREF_THEME_STYLE_KEY = "prefs_key_system_ui_monet_theme_style"
        const val STYLE_SYSTEM = "SYSTEM"

        private const val STYLE_MONOCHROMATIC = "MONOCHROMATIC"
        private const val CLASS_THEME_OVERLAY_CONTROLLER = "com.android.systemui.theme.ThemeOverlayController"
        private const val FIELD_THEME_STYLE = "mThemeStyle"
        private const val METHOD_CREATE_OVERLAYS = "createOverlays"
        private const val METHOD_REEVALUATE = "reevaluateSystemTheme"

        // Matches android.content.theming.ThemeStyle constants accepted by ThemeOverlayController.
        private val SUPPORTED_INT_STYLES = mapOf(
            "TONAL_SPOT" to 1,
            "SPRITZ" to 0,
            "VIBRANT" to 2,
            "EXPRESSIVE" to 3,
            "RAINBOW" to 4,
            "FRUIT_SALAD" to 5,
            STYLE_MONOCHROMATIC to 7
        )
    }
}
