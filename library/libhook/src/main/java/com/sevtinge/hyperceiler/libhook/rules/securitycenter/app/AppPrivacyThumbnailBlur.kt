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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.app

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.provider.Settings
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.java.Methods
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

/**
 * Adds a recents privacy thumbnail blur toggle to SecurityCenter's app details page.
 */
object AppPrivacyThumbnailBlur : BaseHook() {
    private const val FRAGMENT_CLASS = "com.miui.appmanager.fragment.ApplicationsDetailsFragment"
    private const val MIUIX_CHECKBOX_PREF = "miuix.preference.CheckBoxPreference"
    private const val ANDROIDX_CHECKBOX_PREF = "androidx.preference.CheckBoxPreference"
    private const val CATEGORY_KEY = "app_advanced_category"
    private const val PREF_KEY = "hc_app_privacy_thumbnail_blur"
    private const val SETTINGS_BLUR_KEY = "miui_recents_privacy_thumbnail_blur"
    private const val SETTINGS_CLOSE_KEY = "miui_recents_privacy_thumbnail_blur_close"
    private const val TITLE_RES_NAME = "privacy_thumbnail_blur_title"
    private const val EXTRA_PACKAGE_NAME = "package_name"
    private const val EXTRA_PACKAGE_ALT = "package"
    private const val DEFAULT_TITLE = "Blur app previews"
    private const val PREF_ORDER = 100
    private const val METHOD_FIND_PREFERENCE = "findPreference"
    private const val METHOD_SET_CHECKED = "setChecked"

    private var updateCloseListMethod: Method? = null

    override fun useDexKit() = true

    override fun initDexKit(): Boolean {
        updateCloseListMethod = optionalMember<Method>("appPrivacyBlurCloseList") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass("com.miui.permcenter.privacyblur.ThumbnailBlurUtils")
                    modifiers = Modifier.STATIC
                    returnType = "void"
                    paramTypes(String::class.java, Boolean::class.java)
                    addUsingString(SETTINGS_CLOSE_KEY, StringMatchType.Equals)
                }
            }.singleOrNull()
        }
        return true
    }

    override fun init() {
        val fragmentClass = loadClass(FRAGMENT_CLASS, lpparam.classLoader)
        fragmentClass.findMethod {
            name("onCreatePreferences")
            parameterTypes(Bundle::class.java, String::class.java)
        }.createAfterHook { param ->
            ensurePreference(param.thisObject, createIfMissing = true)
        }
        fragmentClass.findMethod {
            name("onResume")
        }.createAfterHook { param ->
            ensurePreference(param.thisObject, createIfMissing = false)
        }
    }

    private fun ensurePreference(fragment: Any, createIfMissing: Boolean) {
        val pkgName = resolvePackageName(fragment)
        if (pkgName.isNullOrEmpty()) return
        val context = resolveContext(fragment) ?: return
        val existing = Methods.callMethod(fragment, METHOD_FIND_PREFERENCE, PREF_KEY)
        if (existing != null) {
            Methods.callMethod(existing, METHOD_SET_CHECKED, readBlurPackages(context).contains(pkgName))
            return
        }
        if (!createIfMissing) return
        val targetGroup = Methods.callMethod(fragment, METHOD_FIND_PREFERENCE, CATEGORY_KEY)
            ?: Methods.callMethod(fragment, "getPreferenceScreen")
            ?: return
        val pref = createCheckBoxPreference(context) ?: return
        val resId = context.resources.getIdentifier(TITLE_RES_NAME, "string", context.packageName)
        Methods.callMethod(pref, "setKey", PREF_KEY)
        Methods.callMethod(pref, "setTitle", if (resId != 0) context.getString(resId) else DEFAULT_TITLE)
        Methods.callMethod(pref, "setOrder", PREF_ORDER)
        Methods.callMethod(pref, "setPersistent", false)
        Methods.callMethod(pref, METHOD_SET_CHECKED, readBlurPackages(context).contains(pkgName))
        bindChangeListener(pref, context, pkgName)
        Methods.callMethod(targetGroup, "addPreference", pref)
    }

    private fun createCheckBoxPreference(context: Context): Any? {
        val prefClass = findClassIfExists(MIUIX_CHECKBOX_PREF, lpparam.classLoader)
            ?: findClassIfExists(ANDROIDX_CHECKBOX_PREF, lpparam.classLoader)
            ?: return null
        return runCatching {
            prefClass.getConstructor(Context::class.java).newInstance(context)
        }.onFailure { err ->
            XposedLog.w(TAG, packageName, "Failed to create blur preference", err)
        }.getOrNull()
    }

    private fun bindChangeListener(pref: Any, context: Context, pkgName: String) {
        val setter = pref.javaClass.methods.firstOrNull { method ->
            val isMatchName = method.name == "setOnPreferenceChangeListener"
            isMatchName && method.parameterTypes.size == 1
        } ?: return
        val listenerType = setter.parameterTypes[0]
        val proxy = Proxy.newProxyInstance(
            listenerType.classLoader,
            arrayOf(listenerType)
        ) { _, method, args ->
            if (method.returnType == Boolean::class.javaPrimitiveType) {
                val checked = args?.getOrNull(1) as? Boolean ?: false
                setBlurEnabled(context, pkgName, checked)
                true
            } else {
                null
            }
        }
        setter.invoke(pref, proxy)
    }

    private fun resolveContext(fragment: Any): Context? {
        return Methods.callMethod(fragment, "getContext") as? Context
            ?: Methods.callMethod(fragment, "getActivity") as? Activity
    }

    private fun resolvePackageName(fragment: Any): String? {
        val args = Methods.callMethod(fragment, "getArguments") as? Bundle
        val fromArgs = args?.getString(EXTRA_PACKAGE_NAME) ?: args?.getString(EXTRA_PACKAGE_ALT)
        if (!fromArgs.isNullOrEmpty()) return fromArgs
        val activity = Methods.callMethod(fragment, "getActivity") as? Activity
        val intent = activity?.intent
        return intent?.getStringExtra(EXTRA_PACKAGE_NAME) ?: intent?.getStringExtra(EXTRA_PACKAGE_ALT)
    }

    private fun readBlurPackages(context: Context): LinkedHashSet<String> {
        val raw = Settings.System.getString(context.contentResolver, SETTINGS_BLUR_KEY).orEmpty()
        val result = LinkedHashSet<String>()
        raw.split(",").forEach { entry ->
            val pkg = entry.trim()
            if (pkg.isNotEmpty()) {
                result.add(pkg)
            }
        }
        return result
    }

    private fun setBlurEnabled(context: Context, pkgName: String, enabled: Boolean) {
        val packages = readBlurPackages(context)
        if (enabled) {
            packages.add(pkgName)
        } else {
            packages.remove(pkgName)
        }
        Settings.System.putString(
            context.contentResolver,
            SETTINGS_BLUR_KEY,
            packages.joinToString(",")
        )
        runCatching {
            updateCloseListMethod?.invoke(null, pkgName, enabled)
        }.onFailure { err ->
            XposedLog.w(TAG, packageName, "Failed to update thumbnail blur close list", err)
        }
    }
}
