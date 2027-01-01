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
package com.sevtinge.hyperceiler.libhook.rules.systemui.plugin

import android.content.ComponentName
import android.content.ContextWrapper
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.AutoSEffSwitchForSystemUi
import com.sevtinge.hyperceiler.libhook.rules.systemui.other.AutoSEffSwitchForSystemUi.isSupportFW
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.aod.AodBlurButton
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.BrightnessIconAutoToggle
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.CCGridForHyperOSKt
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.CustomCardTiles
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.DefaultPluginTheme
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.DisableDeviceManagedNew
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.EnableVolumeBlur
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.HideCollpasedFootButton
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.HideEditButton
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.NewBrightnessPct
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.NewShowVolumePct
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.QSColor
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.QsTileSuperBlur
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.StartCollpasedColumnPress
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.UnlockCarSicknessTile
import com.sevtinge.hyperceiler.libhook.rules.systemui.plugin.systemui.VolumeOrQSBrightnessValue
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.island.FocusNotifLyric
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.island.IslandLyricLayout
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreSmallVersion
import com.sevtinge.hyperceiler.libhook.utils.hookapi.PluginFactory
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import java.lang.ref.WeakReference
import java.util.WeakHashMap

object NewPluginHelperKt : BaseHook() {
    private const val HOT_RELOAD_PLUGIN_LOADER_PREFIX = "NewPluginHelperKt.pluginLoader."

    private val COMPONENT_VOLUME = ComponentName(
        PluginFactory.PLUGIN_COMPONENT_MIUI_SYSTEMUI,
        "miui.systemui.volume.VolumeDialogPlugin"
    )
    private val COMPONENT_QS_TILES = ComponentName(
        PluginFactory.PLUGIN_COMPONENT_MIUI_SYSTEMUI,
        "miui.systemui.quicksettings.LocalMiuiQSTilePlugin"
    )
    private val COMPONENT_CONTROL_CENTER = ComponentName(
        PluginFactory.PLUGIN_COMPONENT_MIUI_SYSTEMUI,
        "miui.systemui.controlcenter.MiuiControlCenter"
    )
    private val COMPONENT_NOTIF_STAT = ComponentName(
        PluginFactory.PLUGIN_COMPONENT_MIUI_SYSTEMUI,
        "miui.systemui.notification.NotificationStatPluginImpl"
    )
    private val COMPONENT_FOCUS_NOTIF = ComponentName(
        PluginFactory.PLUGIN_COMPONENT_MIUI_SYSTEMUI,
        "miui.systemui.notification.FocusNotificationPluginImpl"
    )
    private val COMPONENT_DYNAMIC_ISLAND = ComponentName(
        PluginFactory.PLUGIN_COMPONENT_MIUI_SYSTEMUI,
        "miui.systemui.notification.NotificationDynamicIslandPluginImpl"
    )
    private val COMPONENT_AOD_SHORTCUT = ComponentName(
        PluginFactory.PLUGIN_COMPONENT_MIUI_AOD,
        "com.miui.keyguard.shortcuts.ShortcutPluginImpl"
    )

    private val KNOWN_PLUGIN_COMPONENTS = listOf(
        COMPONENT_VOLUME,
        COMPONENT_QS_TILES,
        COMPONENT_CONTROL_CENTER,
        COMPONENT_NOTIF_STAT,
        COMPONENT_FOCUS_NOTIF,
        COMPONENT_DYNAMIC_ISLAND,
        COMPONENT_AOD_SHORTCUT
    )

    private val loadedHookNamesByLoader = WeakHashMap<ClassLoader, MutableSet<String>>()

    private val isStyle by lazy {
        PrefsBridge.getStringAsInt("system_ui_others_pct_style", 0)
    }

    private fun hotReloadPluginLoaderKey(componentName: ComponentName): String {
        return HOT_RELOAD_PLUGIN_LOADER_PREFIX + componentName.flattenToShortString()
    }

    override fun init() {
        registerHotReloadCleanup {
            synchronized(loadedHookNamesByLoader) {
                loadedHookNamesByLoader.clear()
            }
        }

        // https://github.com/buffcow/Hyper5GSwitch/blob/master/app/src/main/kotlin/cn/buffcow/hyper5g/hooker/PluginLoader.kt
        loadClass($$"com.android.systemui.shared.plugins.PluginInstance$PluginFactory")
            .findMethod { name("createPluginContext") }
            .createAfterHook { it ->
                runCatching {
                    val wrapper = it.result as ContextWrapper
                    onPluginLoaded(PluginFactory(it.thisObject).also { isLoad ->
                        isLoad.pluginCtxRef = WeakReference(wrapper)
                    })
                }.onFailure {
                    XposedLog.e(
                        TAG,
                        lpparam.packageName,
                        "Failed to create plugin context.${it.message}"
                    )
                    return@createAfterHook
                }
            }

        // 热重载后已加载的插件不会再触发 createPluginContext，立即从跨代状态恢复插件 hooks
        for (componentName in KNOWN_PLUGIN_COMPONENTS) {
            val restoredLoader = getHotReloadRuntimeState(
                hotReloadPluginLoaderKey(componentName),
                ClassLoader::class.java
            ) ?: continue
            onPluginClassLoaderLoaded(componentName, restoredLoader)
        }
    }

    private fun onPluginLoaded(factory: PluginFactory) {
        val componentName = factory.mComponentName
        val pluginCtx = factory.pluginCtxRef.get()
        if (pluginCtx == null) {
            XposedLog.e(TAG, lpparam.packageName, "plugin context is null for $componentName")
            return
        }
        val classLoader: ClassLoader = pluginCtx.classLoader
        if (componentName is ComponentName) {
            putHotReloadRuntimeState(hotReloadPluginLoaderKey(componentName), classLoader)
            onPluginClassLoaderLoaded(componentName, classLoader)
        }
    }

    private fun onPluginClassLoaderLoaded(componentName: ComponentName, classLoader: ClassLoader) {
        val mCardStyleTiles = getTileList()

        when (componentName) {
            COMPONENT_VOLUME -> {
                XposedLog.d(TAG, lpparam.packageName, "Plugin for sysui volume loaded.")

                val enabledLoaders = ArrayList<Pair<String, (ClassLoader) -> Unit>>(6)

                if (isStyle == 2 && PrefsBridge.getBoolean("system_cc_volume_showpct_title")) {
                    enabledLoaders.add(
                        Pair(
                            "NewShowVolumePct",
                            NewShowVolumePct::initLoader
                        )
                    )
                }

                if (PrefsBridge.getBoolean("system_ui_plugin_enable_volume_blur")) {
                    enabledLoaders.add(
                        Pair(
                            "EnableVolumeBlur",
                            EnableVolumeBlur::initEnableVolumeBlur
                        )
                    )
                }

                if (PrefsBridge.getBoolean("system_ui_volume_collpased_column_press")) {
                    enabledLoaders.add(
                        Pair(
                            "StartCollpasedColumnPress",
                            StartCollpasedColumnPress::initLoaderHook
                        )
                    )
                }

                if (PrefsBridge.getBoolean("system_ui_volume_hide_foot_button")) {
                    enabledLoaders.add(
                        Pair(
                            "StartCollpasedFootButton",
                            HideCollpasedFootButton::initLoaderHook
                        )
                    )
                }

                if (PrefsBridge.getBoolean("system_ui_other_default_plugin_theme")) {
                    enabledLoaders.add(
                        Pair(
                            "DefaultPluginTheme",
                            DefaultPluginTheme::initDefaultPluginTheme
                        )
                    )
                }

                if (PrefsBridge.getBoolean("system_framework_volume_media_steps_enable")) {
                    enabledLoaders.add(
                        Pair("VolumeMediaStepsPlugin", ::applyPluginVolumeMediaSteps)
                    )
                }

                loadClassLoaders(componentName.toString(), classLoader, enabledLoaders)
            }

            COMPONENT_QS_TILES,
            COMPONENT_CONTROL_CENTER -> {
                XposedLog.d(TAG, lpparam.packageName, "Plugin for sysui qs tiles && control center loaded.")

                val enabledLoaders = ArrayList<Pair<String, (ClassLoader) -> Unit>>(12)

                if ((isStyle == 1) && (PrefsBridge.getBoolean("system_ui_control_center_qs_brightness_top_value_show") || PrefsBridge.getBoolean("system_ui_control_center_qs_volume_top_value_show"))) {
                    enabledLoaders.add(
                        Pair(
                            "VolumeOrQSBrightnessValue",
                            VolumeOrQSBrightnessValue::initVolumeOrQSBrightnessValue
                        )
                    )
                }

                if (PrefsBridge.getBoolean("system_ui_control_center_brightness_icon_toggle_auto")) {
                    enabledLoaders.add(Pair("BrightnessIconAutoToggle", BrightnessIconAutoToggle::initLoaderHook))
                }

                if (PrefsBridge.getBoolean("misound_bluetooth") && !isSupportFW()) {
                    enabledLoaders.add(
                        Pair(
                            "AutoSEffSwitchForSystemUi",
                            AutoSEffSwitchForSystemUi::hookNonFWEffectSwitch
                        )
                    )
                }

                if (PrefsBridge.getBoolean("systemui_plugin_card_tiles_enabled")) {
                    val tileStr = PrefsBridge.getString("systemui_plugin_card_tiles", "")
                    if (!tileStr.isNullOrEmpty()) {
                        enabledLoaders.add(
                            Pair("CustomCardTiles") { cl ->
                                CustomCardTiles.initCustomCardTiles(cl, mCardStyleTiles)
                            }
                        )
                    }
                }

                if (PrefsBridge.getBoolean("system_ui_control_center_hide_edit_botton")) {
                    enabledLoaders.add(Pair("HideEditButton", HideEditButton::initHideEditButton))
                }

                if (PrefsBridge.getBoolean("system_ui_control_center_tile_super_blur")) {
                    enabledLoaders.add(Pair("QsTileSuperBlur", QsTileSuperBlur::initQsTileSuperBlur))
                }

                if (PrefsBridge.getBoolean("system_ui_control_center_rounded_rect")) {
                    enabledLoaders.add(Pair("CCGridForHyperOS", CCGridForHyperOSKt::initCCGridForHyperOS))
                }

                if (PrefsBridge.getBoolean("system_ui_control_center_qs_open_color") || PrefsBridge.getBoolean("system_ui_control_center_qs_big_open_color")) {
                    enabledLoaders.add(Pair("QSColor", QSColor::pluginHook))
                }

                if ((isStyle == 2) && PrefsBridge.getBoolean("system_showpct_title")) {
                    enabledLoaders.add(Pair("NewBrightnessPct", NewBrightnessPct::initLoaderHook))
                }

                if (PrefsBridge.getBoolean("system_ui_control_center_disable_device_managed")) {
                    enabledLoaders.add(Pair("DisableDeviceManaged", DisableDeviceManagedNew::initDisableDeviceManaged))
                }

                if (PrefsBridge.getBoolean("security_center_unlock_car_sickness")) {
                    enabledLoaders.add(Pair("UnlockCarSicknessTile") { cl -> UnlockCarSicknessTile.initUnlockCarSicknessTile(cl) })
                }

                if (PrefsBridge.getBoolean("system_framework_volume_media_steps_enable")) {
                    enabledLoaders.add(Pair("VolumeMediaStepsPlugin", ::applyPluginVolumeMediaSteps))
                }

                loadClassLoaders(componentName.toString(), classLoader, enabledLoaders)
            }

            COMPONENT_NOTIF_STAT,
            COMPONENT_FOCUS_NOTIF -> {
                XposedLog.d(TAG, lpparam.packageName, "Plugin for sysui NotificationStatPluginImpl loaded.")

                val enabledLoaders = ArrayList<Pair<String, (ClassLoader) -> Unit>>(2)
                if (PrefsBridge.getBoolean("system_ui_statusbar_music_switch") || PrefsBridge.getBoolean("system_ui_unlock_all_focus")) {
                    enabledLoaders.add(Pair("FocusNotifLyric", FocusNotifLyric::initLoader))
                }
                if (IslandLyricLayout.isAnyEnabled()) {
                    enabledLoaders.add(Pair("IslandLyricLayout", IslandLyricLayout::initLoader))
                }
                loadClassLoaders(componentName.toString(), classLoader, enabledLoaders)
            }

            COMPONENT_DYNAMIC_ISLAND -> {
                XposedLog.d(TAG, lpparam.packageName, "Plugin for sysui dynamic island loaded.")

                val enabledLoaders = ArrayList<Pair<String, (ClassLoader) -> Unit>>(1)
                if (IslandLyricLayout.isAnyEnabled()) {
                    enabledLoaders.add(Pair("IslandLyricLayout", IslandLyricLayout::initLoader))
                }
                loadClassLoaders(componentName.toString(), classLoader, enabledLoaders)
            }

            COMPONENT_AOD_SHORTCUT -> {
                XposedLog.d(TAG, lpparam.packageName, "Plugin for aod ShortcutPluginImpl loaded.")

                val enabledLoaders = ArrayList<Pair<String, (ClassLoader) -> Unit>>(1)
                if (PrefsBridge.getBoolean("system_ui_lock_screen_blur_button") && isMoreSmallVersion(200, 2f)) {
                    enabledLoaders.add(Pair("AodBlurButton", AodBlurButton::initLoader))
                }
                loadClassLoaders(componentName.toString(), classLoader, enabledLoaders)
            }

            else -> {
                val enabledLoaders = ArrayList<Pair<String, (ClassLoader) -> Unit>>(1)
                loadClassLoaders(componentName.toString(), classLoader, enabledLoaders)
            }
        }
    }

    private fun applyPluginVolumeMediaSteps(classLoader: ClassLoader) {
        val steps = PrefsBridge.getInt("system_framework_volume_media_steps", 15)
        if (steps <= 15) return
        val volumeUtilsClass = runCatching {
            classLoader.loadClass("miui.systemui.util.VolumeUtils")
        }.getOrNull() ?: return
        runCatching {
            volumeUtilsClass.getDeclaredField("MEDIA_VOL_STEPS").apply {
                isAccessible = true
                setInt(null, steps)
            }
        }
        runCatching {
            volumeUtilsClass.getDeclaredField("MEDIA_VOL_STEPS_IS_15").apply {
                isAccessible = true
                setBoolean(null, false)
            }
        }
    }

    private fun loadClassLoaders(
        tag: String,
        classLoader: ClassLoader,
        loaders: List<Pair<String, (ClassLoader) -> Unit>>
    ) {
        for ((name, loader) in loaders) {
            val shouldLoad = synchronized(loadedHookNamesByLoader) {
                val loaded = loadedHookNamesByLoader.getOrPut(classLoader) { HashSet() }
                loaded.add(name)
            }
            if (!shouldLoad) continue
            runCatching {
                loader(classLoader)
                XposedLog.d(TAG, lpparam.packageName, "$name is loaded success.")
            }.onFailure {
                synchronized(loadedHookNamesByLoader) {
                    loadedHookNamesByLoader[classLoader]?.remove(name)
                }
                XposedLog.e(TAG, lpparam.packageName, "[$tag] $name is fail loaded, log: ${it.stackTraceToString()}")
            }
        }
    }

    private fun getTileList(): List<String> {
        val raw = PrefsBridge.getString("systemui_plugin_card_tiles", "")?.removePrefix("List_") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split('|').filter { it.isNotEmpty() }
    }
}