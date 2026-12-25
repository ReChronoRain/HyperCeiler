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

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.media.session.MediaController
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.base.BaseLoad
import org.w3c.dom.Element
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hooks SubScreenCenter media session filtering, playback card gating, immersive lyrics template
 * patching, and the custom playback app picker UI.
 */
class SubScreenMusicHook : BaseHook() {
    private val scope = MediaEventScope()
    private val patchLogged = AtomicBoolean()
    private val playerLogged = AtomicBoolean()
    private val sessions = WeakHashMap<Any, Unit>()
    private val mainHandlerDelegate = lazy { Handler(Looper.getMainLooper()) }
    private val mainHandler by mainHandlerDelegate

    @Volatile
    private var active = true
    private var refreshSessions: Method? = null

    @Volatile
    private var lastMediaEvent: Pair<String, Any>? = null
    private lateinit var host: ClassLoader

    private val preferencesDelegate = lazy {
        // Resolve after application startup, including when this generation was hot loaded.
        val type = host.loadClass("com.xiaomi.subscreencenter.SubScreenCenterApp")
        val instance = type.declaredFields.single { it.type == type && Modifier.isStatic(it.modifiers) }
        instance.isAccessible = true
        MusicAppPreferences(instance.get(null) as Context)
    }
    private val preferences by preferencesDelegate

    override fun init() {
        val loader = getClassLoader()
        val app = getLpparam()?.applicationInfo
        host = loader
        registerHotReloadCleanup {
            active = false
            if (mainHandlerDelegate.isInitialized()) {
                mainHandler.removeCallbacksAndMessages(null)
            }
            if (preferencesDelegate.isInitialized()) {
                preferences.close()
            }
        }
        group("Media session") { installSessions(loader) }
        group("Lyrics template") { installTemplate(loader) }
        group("Music card") {
            val targets = resolve(loader, app)
            installCard(targets)
            group("Music switch restore", required = false) { installRestore(targets.Restore()) }
            group("Music settings", required = false) {
                MusicSettingsHooks(
                    loader = loader,
                    installHook = { method, hooker -> chain(method, hooker) },
                    targets = targets,
                    preferences = { preferences },
                    error = ::logError,
                ) { pkg ->
                    refresh(targets, pkg)
                }.install()
            }
        }
    }

    private fun logError(message: String, cause: Throwable) {
        XposedLog.e(TAG, getPackageName(), message, cause)
    }

    private fun group(name: String, required: Boolean = true, install: () -> Unit) {
        runCatching(install)
            .onSuccess { XposedLog.i(TAG, getPackageName(), "$name hooks installed") }
            .onFailure { t ->
                logError("$name hooks unavailable", t)
                if (required) {
                    BaseLoad.recordHookInitializationFailure("$TAG.$name", t)
                }
            }
    }

    private fun resolve(loader: ClassLoader, app: ApplicationInfo?): MusicTargets {
        // The rear display starts during Direct Boot, before credential storage is available.
        val cache = app?.deviceProtectedDataDir?.let { directory ->
            runCatching { TargetCache(File(app.sourceDir), File(directory, "code_cache")) }
                .onFailure { t -> logError("Target cache unavailable", t) }.getOrNull()
        }
        runCatching {
            cache?.read()?.let {
                val targets = MusicTargets(loader, it)
                targets.Restore()
                XposedLog.i(TAG, getPackageName(), "Using cached DexKit targets")
                return targets
            }
        }.onFailure { logError("Invalid target cache, scanning again", it) }

        val names = scanApk(loader, app) {
            MusicDiscovery(it).discover { cause -> logError("Could not identify switch restore", cause) }
        }
        val targets = MusicTargets(loader, names)
        XposedLog.i(TAG, getPackageName(), "DexKit matched ${targets.event.name} in ${targets.event.declaringClass.name}")
        if (cache != null && "restore" in names) {
            runCatching {
                targets.Restore()
                cache.write(names)
            }.onFailure { logError("Could not cache complete DexKit targets", it) }
        }
        return targets
    }

    private fun installCard(targets: MusicTargets) {
        targets.callers.forEach(::caller)
        caller { targets.event }
        chain(targets.registry) { chain ->
            val stock = chain.proceed() as Boolean
            val pkg = chain.getArg(0) as? String
            if (pkg == null || !scope.matches(pkg)) {
                stock
            } else {
                val allow = runCatching { preferences.selection.allows(pkg, stock) }
                    .onFailure { logError("Could not check player selection", it) }.getOrDefault(stock)
                if (allow && !stock && playerLogged.compareAndSet(false, true)) {
                    XposedLog.i(TAG, getPackageName(), "Accepted an unlisted media player")
                }
                allow
            }
        }
        targets.event.isAccessible = true
        chain(targets.event) { chain ->
            val pkg = readActivePlayer({ targets.eventData(chain.thisObject) }, ::logError)
            lastMediaEvent = pkg?.let { it to requireNotNull(chain.thisObject) }
            if (pkg != null) {
                runCatching { preferences.observe(listOf(pkg)) }
                    .onFailure { logError("Could not remember player", it) }
            }
            scope.withPlayer(pkg) { chain.proceed() }
        }
    }

    private fun refresh(targets: MusicTargets, pkg: String) {
        // Replay on the same main queue as the host. Its handler cancels pending delayed card work.
        mainHandler.post {
            if (active) {
                val event = lastMediaEvent
                if (event != null && event.first == pkg) {
                    runCatching { targets.event.invoke(event.second) }
                        .onFailure { logError("Could not refresh music card", it) }
                }
                synchronized(sessions) { sessions.keys.toList() }.forEach { manager ->
                    runCatching { refreshSessions?.invoke(manager) }
                        .onFailure { logError("Could not refresh media sessions", it) }
                }
            }
        }
    }

    private fun installRestore(targets: MusicTargets.Restore) {
        caller { targets.handler }
        chain(targets.handler) { chain ->
            val pkg = readActivePlayer({
                if (targets.service.get(chain.getArg(0)) == "com.music.service") {
                    targets.cached.get(chain.thisObject) as? Bundle
                } else null
            }, ::logError)
            scope.withPlayer(pkg) { chain.proceed() }
        }
    }

    private fun installSessions(loader: ClassLoader) {
        val method = loader.loadClass("com.miui.maml.elements.MusicController")
            .getDeclaredMethod("getMusicPackageList")
        check(Modifier.isStatic(method.modifiers) && method.returnType == List::class.java)
        val manager = loader.loadClass("com.miui.maml.music.ActiveAudioSessionManager")
        val changed = manager.getDeclaredMethod("handleOnActiveSessionsChanged", List::class.java)
        refreshSessions = manager.getDeclaredMethod("refreshFromMediaSessionService")
        caller { changed }
        caller { requireNotNull(refreshSessions) }
        chain(method) { chain ->
            val stock = chain.proceed() as List<*>
            runCatching {
                // MAML treats an empty list as unrestricted.
                preferences.selection.packages(stock.filterIsInstance<String>()).toList().ifEmpty { listOf("") }
            }.onFailure { logError("Could not read music packages", it) }.getOrDefault(stock)
        }
        chain(changed) { chain ->
            val receiver = requireNotNull(chain.thisObject)
            synchronized(sessions) { sessions[receiver] = Unit }
            val controllers = (chain.getArg(0) as? List<*>)?.filterIsInstance<MediaController>()
            if (controllers == null) {
                chain.proceed()
            } else {
                val filtered = runCatching {
                    preferences.observe(controllers.map { it.packageName })
                    val allowed = method.invoke(null) as List<*>
                    // Filter before diffing so disabling a player also releases existing records.
                    controllers.filter { it.packageName in allowed }
                }.onFailure { logError("Could not filter media sessions", it) }.getOrNull()
                if (filtered == null) chain.proceed() else chain.proceed(arrayOf(filtered))
            }
        }
    }

    private fun installTemplate(loader: ClassLoader) {
        val method = loader.loadClass("com.miui.maml.ResourceManager").getDeclaredMethod("getManifestRoot")
        check(!Modifier.isStatic(method.modifiers) && method.returnType == Element::class.java)
        val rootClass = "com.miui.maml.ScreenElementRoot"
        caller { loader.loadClass(rootClass).getDeclaredMethod("load") }
        caller { loader.loadClass(rootClass).getDeclaredMethod("onConfigurationChanged", Configuration::class.java) }
        chain(method) { chain ->
            val root = chain.proceed()
            if (root is Element) {
                runCatching {
                    if (MusicTemplate.patch(root) && patchLogged.compareAndSet(false, true)) {
                        XposedLog.i(TAG, getPackageName(), "Patched immersive lyrics template")
                    }
                }.onFailure { logError("Could not patch the music template", it) }
            }
            root
        }
    }

    // Missing callers on another ROM must not prevent installing the actual hook.
    private fun caller(resolve: () -> Method) {
        runCatching { deoptimize(resolve()) }.onFailure { logError("Could not deoptimize caller", it) }
    }
}

private fun readActivePlayer(read: () -> Bundle?, onError: (String, Throwable) -> Unit): String? = runCatching {
    val data = read()
    if (data?.getBoolean("active", false) == true) data.getString("packageName") else null
}.onFailure { onError("Could not read the media event", it) }.getOrNull()
