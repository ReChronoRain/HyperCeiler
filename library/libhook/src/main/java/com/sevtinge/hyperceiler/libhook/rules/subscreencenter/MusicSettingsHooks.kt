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

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import io.github.libxposed.api.XposedInterface.Hooker
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/** Bind to the copy of AndroidX/MIUIX loaded by SubScreenCenter, not a second UI runtime. */
internal class MusicSettingsHooks(
    private val loader: ClassLoader,
    private val installHook: (Method, Hooker) -> Unit,
    private val targets: MusicTargets,
    private val preferences: () -> MusicAppPreferences,
    private val error: (String, Throwable) -> Unit,
    private val refresh: (String) -> Unit,
) {
    fun install() {
        val create = requireNotNull(targets.settings)
        val fragment = create.declaringClass
        val activity = fragment.declaredFields.single { Activity::class.java.isAssignableFrom(it.type) }
            .apply { isAccessible = true }
        val ui = HostPreferences(loader)
        val find = fragment.methods.single {
            it.returnType == ui.preference && it.parameterTypes.contentEquals(arrayOf(CharSequence::class.java))
        }
        val update = fragment.declaredMethods.single {
            it.returnType == Void.TYPE && it.parameterTypes.contentEquals(arrayOf(Boolean::class.java, Boolean::class.java))
        }
        val screen = MusicAppSettings(ui, targets, preferences, error, refresh)
        installHook(update) { chain ->
            val instance = chain.thisObject
            val host = activity.get(instance) as? Activity
            if (host == null) {
                chain.proceed()
            } else {
                val page = host.intent.getIntExtra(PAGE, 0)
                if (page == 0) chain.proceed()
                runCatching {
                    val group = requireNotNull(find.invoke(instance, "sub_screen_music_service_category"))
                    if (page == 0) screen.entry(host, group, chain.getArg(0) == true)
                    else screen.show(host, group, page == MORE)
                }.onFailure {
                    error("Could not bind music settings", it)
                    if (page != 0) host.finish()
                }
                null
            }
        }
    }

    companion object {
        const val PAGE = "hyper_back_screen_music_page"
        const val PLAYERS = 1
        const val MORE = 2
    }
}

/** R8 retains the MIUIX widget names but shortens AndroidX members in this host. */
internal class HostPreferences(loader: ClassLoader) {
    val preference = loader.loadClass("androidx.preference.Preference")
    private val group = loader.loadClass("androidx.preference.PreferenceGroup")
    private val text = loader.loadClass("miuix.preference.TextPreference")
    private val check = loader.loadClass("miuix.preference.CheckBoxPreference")
    private val newText = text.getConstructor(Context::class.java, AttributeSet::class.java)
    private val newCheck = check.getConstructor(Context::class.java)
    private val title = preference.getMethod("G", CharSequence::class.java)
    private val icon = preference.getMethod("D", Drawable::class.java)
    private val key = preference.getMethod("E", String::class.java)
    private val visible = preference.getMethod("H", Boolean::class.java)
    private val notifyChanged = preference.getMethod("n")
    private val checked = check.getMethod("setChecked", Boolean::class.java)
    private val intent = preference.getField("m")
    private val parent = preference.getField("L")
    private val listener = preference.getField("e")
    private val layout = preference.getField("F")
    private val value = text.getField("Z")
    private val add = group.getMethod("L", preference)
    private val find = group.getMethod("M", CharSequence::class.java)
    private val clear = group.getMethod("O")
    private val remove = group.getMethod("P", preference)
    private var appLayout = 0

    fun entry(host: Activity, category: Any, label: String, enabled: Boolean): Any {
        val id = "hyper_music_players"
        val row = find.invoke(category, id) ?: link(host, category, label, MusicSettingsHooks.PLAYERS, id)
        visible.invoke(row, enabled)
        return row
    }

    fun count(row: Any, count: String) {
        value.set(row, count)
        notifyChanged.invoke(row)
    }

    fun prepare(category: Any) {
        val root = parent.get(category)
        for (key in listOf("sub_screen_music_service_image", "sub_screen_music_lyric_category")) {
            find.invoke(root, key)?.let { remove.invoke(root, it) }
        }
        clear.invoke(category)
    }

    fun link(host: Activity, category: Any, label: String, page: Int, id: String? = null): Any {
        val row = newText.newInstance(host, null)
        title.invoke(row, label)
        if (id != null) key.invoke(row, id)
        intent.set(row, Intent(host, host.javaClass).putExtra(MusicSettingsHooks.PAGE, page))
        add.invoke(category, row)
        return row
    }

    fun message(host: Activity, category: Any, label: String) {
        val row = newText.newInstance(host, null)
        title.invoke(row, label)
        add.invoke(category, row)
    }

    fun player(host: Activity, category: Any, app: MusicAppSettings.Player, allow: Boolean, change: (Boolean) -> Boolean) {
        val row = newCheck.newInstance(host)
        // No key: the host must not persist an extra copy of the switch in its default preferences.
        title.invoke(row, app.label)
        icon.invoke(row, app.icon)
        if (appLayout == 0) {
            appLayout = host.resources.getIdentifier("miuix_preference_app_layout", "layout", host.packageName)
        }
        if (appLayout != 0) layout.setInt(row, appLayout)
        checked.invoke(row, allow)
        val type = listener.type
        listener.set(
            row,
            Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
                when (method.name) {
                    "toString" -> "MusicPlayerChange"
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.firstOrNull()
                    else -> change(args!![1] as Boolean)
                }
            },
        )
        add.invoke(category, row)
    }
}
