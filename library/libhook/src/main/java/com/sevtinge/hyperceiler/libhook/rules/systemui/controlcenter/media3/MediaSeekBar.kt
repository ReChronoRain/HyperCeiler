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

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.text.format.DateUtils
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.updateMargins
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter.media3.CustomBackground.isIsland
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Hardware.isDarkMode
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px
import com.sevtinge.hyperceiler.libhook.utils.api.dp
import com.sevtinge.hyperceiler.libhook.utils.api.dpFloat
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.PublicClass.hyperProgressSeekBar
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.PublicClass.mediaViewHolderNew
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.PublicClass.miuiIslandMediaViewBinderImpl
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.PublicClass.miuiIslandMediaViewHolder
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.PublicClass.miuiMediaViewControllerImpl
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.PublicClass.seekBarObserver
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.PublicClass.seekBarObserverNew
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.media.getMediaViewHolderFieldAs
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.progress.CometSeekBar
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.progress.SquigglySeekBar
import com.sevtinge.hyperceiler.libhook.utils.hookapi.systemui.controlcenter.progress.ThumbStyle
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.getIdByName
import io.github.lingqiqi5211.ezhooktool.xposed.EzXposed.appContext
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.afterHookConstructor
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.afterHookMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.beforeHookMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.findFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getAdditionalInstanceField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setAdditionalInstanceField

object MediaSeekBar : BaseHook() {
    private const val KEY_REAL_SEEKBAR = "KEY_REAL_PROGRESS_BAR"

    // ==================== 通知中心配置 ====================
    private val ncOn by lazy {
        PrefsBridge.getBoolean("system_ui_control_center_media_control_progress_on")
    }
    private val ncProgressMode by lazy {
        PrefsBridge.getStringAsInt("system_ui_control_center_media_control_progress_mode", 0)
    }
    private val ncThumbMode by lazy {
        PrefsBridge.getStringAsInt("system_ui_control_center_media_control_progress_thumb_mode", 0)
    }
    private val ncProgressThickness by lazy {
        PrefsBridge.getInt("system_ui_control_center_media_control_progress_thickness", 80)
    }
    private val ncCornerRadius by lazy {
        PrefsBridge.getInt("system_ui_control_center_media_control_progress_corner_radius", 36)
    }
    private val ncProgressComet by lazy {
        PrefsBridge.getBoolean("system_ui_control_center_media_control_progress_comet")
    }
    private val ncProgressRound by lazy {
        PrefsBridge.getBoolean("system_ui_control_center_media_control_progress_round")
    }
    private val ncProgressColorFromMedia by lazy {
        PrefsBridge.getBoolean("system_ui_control_center_media_control_progress_color_from_media", true)
    }

    private val ncCustomThumbStyle by lazy {
        when (ncThumbMode) {
            1 -> ThumbStyle.VerticalBar
            2 -> if (ncProgressRound) ThumbStyle.RoundRect else ThumbStyle.Hidden
            else -> ThumbStyle.Circle
        }
    }

    // ==================== 灵动岛配置 ====================
    private val diOn by lazy {
        PrefsBridge.getBoolean("system_ui_island_media_control_progress_on")
    }
    private val diProgressMode by lazy {
        PrefsBridge.getStringAsInt("system_ui_island_media_control_progress_mode", 0)
    }
    private val diThumbMode by lazy {
        PrefsBridge.getStringAsInt("system_ui_island_media_control_progress_thumb_mode", 0)
    }
    private val diProgressThickness by lazy {
        PrefsBridge.getInt("system_ui_island_media_control_progress_thickness", 6)
    }
    private val diCornerRadius by lazy {
        PrefsBridge.getInt("system_ui_island_media_control_progress_corner_radius", 36)
    }
    private val diProgressComet by lazy {
        PrefsBridge.getBoolean("system_ui_island_media_control_progress_comet")
    }
    private val diProgressRound by lazy {
        PrefsBridge.getBoolean("system_ui_island_media_control_progress_round")
    }
    private val diProgressColorFromMedia by lazy {
        PrefsBridge.getBoolean("system_ui_island_media_control_progress_color_from_media", true)
    }

    private val diCustomThumbStyle by lazy {
        when (diThumbMode) {
            1 -> ThumbStyle.VerticalBar
            2 -> if (diProgressRound) ThumbStyle.RoundRect else ThumbStyle.Hidden
            else -> ThumbStyle.Circle
        }
    }

    // ==================== 公共字段 ====================
    private val ncBackgroundStyle by lazy {
        PrefsBridge.getStringAsInt("system_ui_control_center_media_control_background_mode", 0)
    }
    private val ncAlwaysDark by lazy {
        PrefsBridge.getBoolean("system_ui_control_center_media_control_always_dark")
    }

    private val clzProgress by lazy {
        findClassIfExists("com.android.systemui.media.controls.ui.viewmodel.SeekBarViewModel\$Progress")
    }
    private val clzSeekBarViewModel by lazy {
        findClassIfExists("com.android.systemui.media.controls.ui.viewmodel.SeekBarViewModel")
    }

    private val fldProgressSeekBarMinHeight by lazy {
        hyperProgressSeekBar?.findFieldOrNull("mProgressSeekBarMinHeight")
    }
    private val fldProgressHeight by lazy {
        hyperProgressSeekBar?.findFieldOrNull("mProgressHeight")
    }
    private val fldListening by lazy { clzProgress?.findFieldOrNull("listening") }
    private val fldSeekAvailable by lazy { clzProgress?.findFieldOrNull("seekAvailable") }
    private val fldPlaying by lazy { clzProgress?.findFieldOrNull("playing") }
    private val fldScrubbing by lazy { clzProgress?.findFieldOrNull("scrubbing") }
    private val fldEnabled by lazy { clzProgress?.findFieldOrNull("enabled") }
    private val fldDuration by lazy { clzProgress?.findFieldOrNull("duration") }
    private val fldElapsedTime by lazy { clzProgress?.findFieldOrNull("elapsedTime") }

    private val fldFalsingManager by lazy {
        clzSeekBarViewModel?.findFieldOrNull("falsingManager")
    }
    private val ctorSeekBarChangeListener by lazy {
        findClassIfExists($$"com.android.systemui.media.controls.ui.viewmodel.SeekBarViewModel$SeekBarChangeListener")
            ?.constructors?.firstOrNull { it.parameterCount == 2 }
    }

    private val mediaBgViewId by lazy {
        appContext.getIdByName("media_progress_bar")
    }

    override fun init() {
        if (ncOn) {
            initNotificationCenter()
        }
        if (isIsland && diOn) {
            initDynamicIsland()
        }
    }

    // ==================== 通知中心 ====================

    private fun initNotificationCenter() {
        if (ncProgressMode == 0) {
            initNcDefaultProgressWidth()
            return
        }
        initNcCustomSeekBar()
    }

    private fun initNcDefaultProgressWidth() {
        if (hyperProgressSeekBar == null) return
        // R8 can leave MiuiMediaViewHolder with no constructors in the OS4 DEX.
        val track = if (isMoreHyperOSVersion(4f)) MediaTrackHeight.probe(miuiMediaViewControllerImpl) else null
        if (track != null && hookMethod(track.attach, object : IMethodHook {
            override fun after(param: HookParam) {
                if (!param.hasThrowable && !param.isSkipped) {
                    val applied = track.apply(param.thisObject, param.args[0], ncProgressThickness)
                    XposedLog.d(TAG, lpparam.packageName, "MIUI notification track height applied=$applied")
                }
            }
        }) != null) return

        mediaViewHolderNew?.afterHookConstructor {
            val seekBar = it.thisObject.getObjectFieldOrNullAs<SeekBar>("seekBar") ?: return@afterHookConstructor
            if (hyperProgressSeekBar?.isInstance(seekBar) != true) return@afterHookConstructor
            applyProgressHeight(seekBar, notificationTrackHeight(seekBar))
        }
    }

    private fun initNcLegacyProgress() {
        mediaViewHolderNew?.afterHookConstructor {
            getOrCreateRealSeekBar(it.thisObject, false)
        }

        val progressClass = clzProgress
        val progressControllerClass = miuiMediaViewControllerImpl
        val seekBarChanged = progressControllerClass?.declaredMethods?.firstOrNull {
            it.name == "seekBarChanged" && it.parameterCount == 1 &&
                it.parameterTypes[0] == progressClass
        }

        if (seekBarChanged != null) {
            requireNotNull(progressControllerClass).beforeHookMethod(
                "seekBarChanged",
                requireNotNull(progressClass)
            ) { param ->
                val holder = param.thisObject.getObjectFieldOrNull("holder") ?: return@beforeHookMethod
                val vmProgress = param.args[0] ?: return@beforeHookMethod
                onProgressChanged(holder, vmProgress, false)
                param.result = null
            }
        } else if (isMoreAndroidVersion(36)) {
            seekBarObserverNew?.beforeHookMethod("onChanged") {
                val owner =
                    it.thisObject.getObjectFieldOrNull($$"this$0") ?: return@beforeHookMethod
                val holder =
                    owner.getObjectFieldOrNull("holder") ?: return@beforeHookMethod
                val vmProgress = it.args[0] ?: return@beforeHookMethod
                onProgressChanged(holder, vmProgress, false)
                it.result = null
            }
        } else {
            seekBarObserver?.beforeHookMethod("onChanged") {
                val holder =
                    it.thisObject.getObjectFieldOrNull("holder") ?: return@beforeHookMethod
                val vmProgress = it.args[0] ?: return@beforeHookMethod
                onProgressChanged(holder, vmProgress, false)
                it.result = null
            }
        }
    }

    private fun initNcCustomSeekBar() {
        val controllerClass = miuiMediaViewControllerImpl
        val bridge = if (isMoreHyperOSVersion(4f)) {
            MediaRenderBridge.probe(controllerClass) { holder, create ->
                if (create) getOrCreateRealSeekBar(holder, false)
                else holder.getAdditionalInstanceField(KEY_REAL_SEEKBAR) as? SeekBar
            }
        } else null
        if (bridge == null) initNcLegacyProgress()
        if (controllerClass == null) return

        val fldEnableFullAod = findClassIfExists(
            "com.android.systemui.statusbar.notification.fullaod.NotifiFullAodController"
        )?.findFieldOrNull("mEnableFullAod")
        val metLazyGet = findClassIfExists("dagger.Lazy")
            ?.declaredMethods?.firstOrNull { it.name == "get" }

        // MIUI calls both callbacks inside attach(), before its native listener exists.
        // Only the successful attach callback may create a replacement on this path.
        fun currentBar(holder: Any): SeekBar? = if (bridge == null) {
            getOrCreateRealSeekBar(holder, false)
        } else {
            holder.getAdditionalInstanceField(KEY_REAL_SEEKBAR) as? SeekBar
        }

        fun applyColor(owner: Any, holder: Any, seekBar: SeekBar) {
            val controller = owner.getObjectFieldOrNull("fullAodController")
                ?.let { metLazyGet?.invoke(it) }
            val enableFullAod = fldEnableFullAod?.get(controller) == true
            val isDark = enableFullAod || isDarkMode() || (ncBackgroundStyle == 0 && ncAlwaysDark)
            val mediaColor = if (ncProgressColorFromMedia) {
                CustomBackgroundOS4.seekBarColor(holder)
                    ?: AmbientLightOS4.seekBarColor(holder, isDark)
            } else {
                null
            }
            val fallbackColor = if (isDark) Color.WHITE else Color.BLACK
            if (!applySeekBarColor(holder, mediaColor ?: fallbackColor, false)) {
                seekBar.progressTintList = ColorStateList.valueOf(mediaColor ?: fallbackColor)
            }
            XposedLog.d(TAG, lpparam.packageName, "updateForegroundColors: isDark=$isDark (fullAod=$enableFullAod, alwaysDark=$ncAlwaysDark, mediaColor=$mediaColor)")
        }

        if (bridge == null) controllerClass.apply {
            afterHookMethod("detach") { param ->
                val holder = param.thisObject.getObjectFieldOrNull("holder") ?: return@afterHookMethod
                getOrCreateRealSeekBar(holder, false)?.setOnSeekBarChangeListener(null)
            }

            afterHookMethod("attach") { param ->
                val holder = param.thisObject.getObjectFieldOrNull("holder") ?: return@afterHookMethod
                val seekBarViewModel = param.thisObject.getObjectFieldOrNull("seekBarViewModel") ?: return@afterHookMethod
                bindSeekBarListener(holder, seekBarViewModel, false)
            }
        }

        controllerClass.apply {
            afterHookMethod("onFullAodStateChanged") { param ->
                val holder = param.thisObject.getObjectFieldOrNull("holder") ?: return@afterHookMethod
                val toFullAod = param.args[0] as Boolean
                currentBar(holder)?.visibility = if (toFullAod) View.GONE else View.VISIBLE
            }

            afterHookMethod("updateForegroundColors") { param ->
                val holder = param.thisObject.getObjectFieldOrNull("holder") ?: return@afterHookMethod
                val seekBar = currentBar(holder) ?: return@afterHookMethod
                applyColor(param.thisObject ?: return@afterHookMethod, holder, seekBar)
            }
        }

        if (bridge == null) return
        // Install the sole creator last. Partial registration can never remove the native bar.
        checkNotNull(hookMethod(bridge.render, object : IMethodHook {
            override fun after(param: HookParam) {
                if (!param.hasThrowable && !param.isSkipped) {
                    bridge.rendered(param.thisObject, param.args[0])
                }
            }
        }))
        checkNotNull(hookMethod(bridge.detach, object : IMethodHook {
            override fun before(param: HookParam) {
                bridge.detaching(param.thisObject)
            }
        }))
        checkNotNull(hookMethod(bridge.attach, object : IMethodHook {
            override fun after(param: HookParam) {
                if (param.hasThrowable || param.isSkipped) return
                val holder = param.args[0] ?: return
                val bar = bridge.attached(param.thisObject, holder) ?: return
                val owner = param.thisObject ?: return
                runCatching { applyColor(owner, holder, bar) }
                    .onFailure { XposedLog.e(TAG, lpparam.packageName, "Unable to tint MIUI seek bar", it) }
            }
        }))
    }

    // ==================== 灵动岛 ====================

    private fun initDynamicIsland() {
        if (diProgressMode == 0) {
            initDiDefaultProgressWidth()
            return
        }
        initDiCustomSeekBar()
    }

    private fun initDiDefaultProgressWidth() {
        if (hyperProgressSeekBar == null) return
        // OS4 can inline both island holder constructors. Match the binder and both roles first.
        val tracks = if (isMoreHyperOSVersion(4f)) MediaTrackHeight.probeIsland(miuiIslandMediaViewBinderImpl) else null
        if (tracks != null && hookMethod(tracks.first().attach, object : IMethodHook {
            override fun after(param: HookParam) {
                if (param.hasThrowable || param.isSkipped) return
                for (i in tracks.indices) {
                    tracks[i].apply(param.thisObject, param.args[i], diProgressThickness)
                }
            }
        }) != null) return

        miuiIslandMediaViewHolder?.afterHookConstructor {
            val seekBar = it.thisObject.getMediaViewHolderFieldAs<SeekBar>("seekBar", true) ?: return@afterHookConstructor
            if (hyperProgressSeekBar?.isInstance(seekBar) != true) return@afterHookConstructor
            applyProgressHeight(seekBar, dp2px(seekBar.context, diProgressThickness.toFloat()))
        }
    }

    private fun initDiRenderState(binder: Class<*>) {
        val slots = MediaRenderBridge.probeIsland(binder) { holder, create ->
            if (create) getOrCreateRealSeekBar(holder, true)
            else holder.getAdditionalInstanceField(KEY_REAL_SEEKBAR) as? SeekBar
        } ?: return
        // onRenderState commits each slot separately via seekBarChanged(state, holder, dummy).
        // Observe the committed values. Never replace the original rendering or its touch checks.
        val methods = slots.first()
        checkNotNull(hookMethod(methods.render, object : IMethodHook {
            override fun after(param: HookParam) {
                if (param.hasThrowable || param.isSkipped) return
                for (slot in slots) slot.rendered(param.thisObject, param.args[0])
            }
        }))
        checkNotNull(hookMethod(methods.detach, object : IMethodHook {
            override fun before(param: HookParam) {
                for (slot in slots) slot.detaching(param.thisObject)
            }
        }))
        // The only creator is installed last, after rendering and cleanup are available.
        checkNotNull(hookMethod(methods.attach, object : IMethodHook {
            override fun after(param: HookParam) {
                if (param.hasThrowable || param.isSkipped) return
                for (i in slots.indices) {
                    val holder = param.args[i] ?: continue
                    slots[i].attached(param.thisObject, holder) ?: continue
                    if (diProgressColorFromMedia) runCatching {
                        val color = CustomBackgroundOS4.seekBarColor(holder)
                            ?: AmbientLightOS4.seekBarColor(holder, true)
                        if (color != null) applySeekBarColor(holder, color, true)
                    }.onFailure { XposedLog.e(TAG, lpparam.packageName, "Unable to tint island seek bar", it) }
                }
            }
        }))
    }

    private fun initDiCustomSeekBar() {
        val binder = miuiIslandMediaViewBinderImpl
        if (isMoreHyperOSVersion(4f) && binder != null && binder.declaredMethods.none {
                it.name.contains("seekBarChanged") && java.lang.reflect.Modifier.isStatic(it.modifiers) && it.parameterCount == 3
            }) {
            // An unrecognized instance ABI must keep the stock controls, including their listeners.
            initDiRenderState(binder)
            return
        }
        miuiIslandMediaViewHolder?.afterHookConstructor {
            getOrCreateRealSeekBar(it.thisObject, true)
        }

        miuiIslandMediaViewBinderImpl?.let { binderClass ->
            binderClass.declaredMethods.firstOrNull {
                it.name.contains("seekBarChanged") && java.lang.reflect.Modifier.isStatic(it.modifiers) && it.parameterCount == 3
            }?.let { method ->
                binderClass.beforeHookMethod(method.name, *method.parameterTypes) { param ->
                    val holder = param.args[2] ?: return@beforeHookMethod
                    val vmProgress = param.args[1] ?: return@beforeHookMethod
                    onProgressChanged(holder, vmProgress, true)
                    param.result = null
                }
            }

            binderClass.afterHookMethod("detach") { param ->
                val holder = param.thisObject.getObjectFieldOrNull("holder") ?: return@afterHookMethod
                val dummyHolder = param.thisObject.getObjectFieldOrNull("dummyHolder") ?: return@afterHookMethod
                getOrCreateRealSeekBar(holder, true)?.setOnSeekBarChangeListener(null)
                getOrCreateRealSeekBar(dummyHolder, true)?.setOnSeekBarChangeListener(null)
            }

            binderClass.afterHookMethod("attach") { param ->
                val holder = param.thisObject.getObjectFieldOrNull("holder") ?: return@afterHookMethod
                val dummyHolder = param.thisObject.getObjectFieldOrNull("dummyHolder") ?: return@afterHookMethod
                val seekBarViewModel = param.thisObject.getObjectFieldOrNull("seekBarViewModel") ?: return@afterHookMethod
                bindSeekBarListener(holder, seekBarViewModel, true)
                bindSeekBarListener(dummyHolder, seekBarViewModel, true)
            }
        }
    }

    // ==================== 公共方法 ====================

    private fun notificationTrackHeight(bar: SeekBar): Int =
        MediaTrackHeight.pixels(ncProgressThickness, bar.resources.displayMetrics.density)

    private fun applyProgressHeight(seekBar: SeekBar, pixels: Int) {
        val height = pixels and -2
        fldProgressSeekBarMinHeight?.apply { isAccessible = true }?.set(seekBar, height)
        fldProgressHeight?.apply { isAccessible = true }?.set(seekBar, height)
    }

    fun applySeekBarColor(holder: Any, color: Int, isDynamicIsland: Boolean): Boolean {
        val enabled = if (isDynamicIsland) diProgressColorFromMedia else ncProgressColorFromMedia
        if (!enabled) return false
        val seekBar = holder.getAdditionalInstanceField(KEY_REAL_SEEKBAR) as? SeekBar
            ?: if (isDynamicIsland) {
                holder.getMediaViewHolderFieldAs<SeekBar>("seekBar", true)
            } else {
                holder.getObjectFieldOrNullAs<SeekBar>("seekBar")
            } ?: return false
        seekBar.progressTintList = ColorStateList.valueOf(color)

        if (hyperProgressSeekBar?.isInstance(seekBar) == true) {
            seekBar.getObjectFieldOrNullAs<Paint>("mPaint")?.colorFilter =
                PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
            val alpha = color ushr 24
            val disabled = (color and 0x00ffffff) or ((alpha * 0.3f).toInt() shl 24)
            val background = (color and 0x00ffffff) or ((alpha * 0.2f).toInt() shl 24)
            runCatching {
                BaseHook.callMethod(seekBar, "setForegroundPrimaryColor", color)
                BaseHook.callMethod(seekBar, "setForegroundPrimaryDisableColor", disabled)
                BaseHook.callMethod(seekBar, "setBackgroundPrimaryColor", background)
                BaseHook.callMethod(seekBar, "setBackgroundPrimaryDisableColor", background)
            }.onFailure {
                XposedLog.e(TAG, lpparam.packageName, "Unable to apply media color to HyperProgressSeekBar", it)
            }
        }
        return true
    }

    private fun bindSeekBarListener(holder: Any, seekBarViewModel: Any, isDynamicIsland: Boolean) {
        val seekBar = getOrCreateRealSeekBar(holder, isDynamicIsland) ?: return
        val attachTouchHandlers = clzSeekBarViewModel?.declaredMethods?.firstOrNull {
            it.name == "attachTouchHandlers" && it.parameterCount == 1 &&
                it.parameterTypes[0] == SeekBar::class.java
        }
        if (attachTouchHandlers != null) {
            runCatching {
                attachTouchHandlers.isAccessible = true
                attachTouchHandlers.invoke(seekBarViewModel, seekBar)
            }.onFailure {
                XposedLog.e(TAG, lpparam.packageName, "Unable to bind OEM seek listener", it)
            }
            return
        }

        val falsingManager = fldFalsingManager?.get(seekBarViewModel)
        val listener = ctorSeekBarChangeListener?.newInstance(seekBarViewModel, falsingManager) as? SeekBar.OnSeekBarChangeListener
        seekBar.setOnSeekBarChangeListener(listener)
    }

    @SuppressLint("SetTextI18n")
    private fun onProgressChanged(holder: Any, vmProgress: Any, isDynamicIsland: Boolean) {
        val seekBar = getOrCreateRealSeekBar(holder, isDynamicIsland) ?: return
        val elapsedTimeView = holder.getMediaViewHolderFieldAs<TextView>("elapsedTimeView", isDynamicIsland)
        val totalTimeView = holder.getMediaViewHolderFieldAs<TextView>("totalTimeView", isDynamicIsland)

        val listening = fldListening?.get(vmProgress) == true
        val seekAvailable = fldSeekAvailable?.get(vmProgress) == true
        val playing = fldPlaying?.get(vmProgress) == true
        val scrubbing = fldScrubbing?.get(vmProgress) == true
        val enabled = fldEnabled?.get(vmProgress) == true
        val duration = fldDuration?.get(vmProgress) as? Int ?: 0
        val elapsedTime = fldElapsedTime?.get(vmProgress) as? Int

        if (enabled) {
            totalTimeView?.text = DateUtils.formatElapsedTime(duration / 1000L)
            seekBar.isEnabled = seekAvailable
            seekBar.max = duration
            elapsedTime?.let {
                elapsedTimeView?.text = DateUtils.formatElapsedTime(it / 1000L)
                if (!scrubbing) seekBar.progress = it
            }
            if (seekBar is SquigglySeekBar) {
                seekBar.animate = playing && !scrubbing && listening
                seekBar.transitionEnabled = !seekAvailable
            }
        } else {
            seekBar.isEnabled = false
            seekBar.progress = 0
            seekBar.contentDescription = ""
            elapsedTimeView?.text = "00:00"
            totalTimeView?.text = "00:00"
            if (seekBar is SquigglySeekBar) {
                seekBar.animate = false
            }
        }
    }

    private fun getOrCreateRealSeekBar(holder: Any, isDynamicIsland: Boolean): SeekBar? {
        val existing = holder.getAdditionalInstanceField(KEY_REAL_SEEKBAR) as? SeekBar
        if (existing != null) return existing

        val mode = if (isDynamicIsland) diProgressMode else ncProgressMode
        val comet = if (isDynamicIsland) diProgressComet else ncProgressComet
        val thumb = if (isDynamicIsland) diCustomThumbStyle else ncCustomThumbStyle

        val origSeekBar = if (isDynamicIsland) {
            holder.getMediaViewHolderFieldAs<SeekBar>("seekBar", true)
        } else {
            holder.getObjectFieldOrNullAs<SeekBar>("seekBar")
        } ?: return null

        val parent = origSeekBar.parent as? ViewGroup ?: return null
        val context = origSeekBar.context
        val index = (parent.indexOfChild(origSeekBar) + 1).coerceIn(0, parent.childCount)

        val realSeekBar: SeekBar = when (mode) {
            1 -> {
                // SquigglySeekBar（波浪线进度条）
                SquigglySeekBar(context).apply {
                    id = mediaBgViewId
                    layoutParams = origSeekBar.layoutParams?.apply {
                        (this as? ViewGroup.MarginLayoutParams)?.updateMargins(top = 0, bottom = 0)
                    }
                    thumbStyle = thumb
                    waveLength = 20.dpFloat(context)
                    lineAmplitude = 1.5.dpFloat(context)
                    phaseSpeed = 8.dpFloat(context)
                    strokeWidth = 2.dpFloat(context)
                }
            }
            2 -> {
                // CometSeekBar（圆滑自定义进度条）
                val cornerRadius = if (isDynamicIsland) diCornerRadius else ncCornerRadius
                CometSeekBar(context).apply {
                    id = mediaBgViewId
                    layoutParams = origSeekBar.layoutParams?.apply {
                        (this as? ViewGroup.MarginLayoutParams)?.updateMargins(top = 0, bottom = 0)
                    }
                    progressHeight = when {
                        !isDynamicIsland -> notificationTrackHeight(origSeekBar)
                        isMoreHyperOSVersion(4f) -> MediaTrackHeight.islandPixels(diProgressThickness, resources.displayMetrics.density)
                        else -> (diProgressThickness * 8).dp
                    }
                    progressCornerRadius = cornerRadius.dp.toFloat()
                    cometEffect = comet
                    thumbStyle = thumb
                }
            }
            else -> return null
        }

        parent.addView(realSeekBar, index)
        parent.removeView(origSeekBar)
        holder.setAdditionalInstanceField(KEY_REAL_SEEKBAR, realSeekBar)
        XposedLog.d(TAG, lpparam.packageName, "getOrCreateRealSeekBar: created mode=$mode isDI=$isDynamicIsland")
        return realSeekBar
    }
}
