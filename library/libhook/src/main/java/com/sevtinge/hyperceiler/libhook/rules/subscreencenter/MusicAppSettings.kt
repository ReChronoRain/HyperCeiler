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

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import java.text.Collator
import java.util.WeakHashMap
import kotlin.concurrent.thread

// Package queries use SubScreenCenter's context and its existing QUERY_ALL_PACKAGES grant.
@SuppressLint("QueryPermissionsNeeded")
internal class MusicAppSettings(
    private val ui: HostPreferences,
    private val targets: MusicTargets,
    private val preferences: () -> MusicAppPreferences,
    private val error: (String, Throwable) -> Unit,
    private val refresh: (String) -> Unit,
) {
    class Player(val pkg: String, val label: String, val icon: Drawable)

    private val requests = WeakHashMap<Activity, Any>()
    private val flags = PackageManager.ApplicationInfoFlags.of(0)

    private fun Activity.chinese() = resources.configuration.locales[0].language == "zh"
    private fun Activity.titleText() = if (chinese()) "媒体播放" else "Media playback"
    private fun Activity.moreText() = if (chinese()) "查看更多应用" else "More apps"

    fun entry(host: Activity, category: Any, enabled: Boolean) {
        val row = ui.entry(host, category, host.titleText(), enabled)
        if (!enabled) return
        load(host, {
            val allowed = preferences().selection.packages(targets.stockPlayers())
            host.packageManager.getInstalledApplications(flags).count { it.enabled && it.packageName in allowed }
        }) { count ->
            ui.count(row, if (host.chinese()) "已开启 $count 个" else "$count enabled")
        }
    }

    fun show(host: Activity, category: Any, more: Boolean) {
        host.title = if (more) host.moreText() else host.titleText()
        val prefs = preferences()
        ui.prepare(category)
        ui.message(host, category, if (host.chinese()) "正在加载…" else "Loading…")
        load(host, {
            val stock = targets.stockPlayers()
            stock to players(host.packageManager, stock, prefs, more)
        }) { (stock, players) ->
            ui.prepare(category)
            for (app in players) {
                ui.player(host, category, app, prefs.selection.allows(app.pkg, app.pkg in stock)) { allow ->
                    runCatching {
                        prefs.change(app.pkg, allow)
                        refresh(app.pkg)
                    }.onFailure { error("Could not change player selection", it) }.isSuccess
                }
            }
            if (players.isEmpty()) ui.message(host, category, if (host.chinese()) "无应用" else "No apps")
            if (!more) ui.link(host, category, host.moreText(), MusicSettingsHooks.MORE)
        }
    }

    private fun players(pm: PackageManager, stock: Set<String>, prefs: MusicAppPreferences, more: Boolean): List<Player> {
        fun packages(category: String) = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(category),
            PackageManager.ResolveInfoFlags.of(0),
        ).mapTo(hashSetOf()) { it.activityInfo.packageName }

        val visible = if (more) packages(Intent.CATEGORY_LAUNCHER) else emptySet()
        val known = stock + prefs.seen + prefs.selection.enabled + prefs.selection.disabled +
            packages(Intent.CATEGORY_APP_MUSIC)
        val collator = Collator.getInstance()
        return pm.getInstalledApplications(flags).asSequence()
            .filter { it.enabled && it.packageName != "com.xiaomi.subscreencenter" }
            .filter {
                val player = it.packageName in known || it.category == ApplicationInfo.CATEGORY_AUDIO
                val userApp = it.flags and ApplicationInfo.FLAG_SYSTEM == 0
                if (more) !player && (userApp || it.packageName in visible) else player
            }
            .map { app ->
                val label = runCatching { app.loadLabel(pm).toString() }.getOrDefault(app.packageName)
                val icon = runCatching { app.loadIcon(pm) }.getOrElse { pm.defaultActivityIcon }
                Player(app.packageName, label, icon)
            }
            .sortedWith(compareBy(collator) { it.label })
            .toList()
    }

    private fun <T> load(host: Activity, work: () -> T, bind: (T) -> Unit) {
        val token = Any()
        requests[host] = token
        thread(name = "MusicAppSettings") {
            val result = runCatching(work)
            host.runOnUiThread {
                if (!host.isDestroyed && !host.isFinishing && requests[host] === token) {
                    result.mapCatching(bind).onFailure {
                        error("Could not load music apps", it)
                        if (host.intent.hasExtra(MusicSettingsHooks.PAGE)) host.finish()
                    }
                }
            }
        }
    }
}
