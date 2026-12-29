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

package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.battery

import android.annotation.SuppressLint
import android.content.Context
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import android.content.SharedPreferences
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Message
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.StatusBarRefreshClock
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px
import com.sevtinge.hyperceiler.libhook.utils.api.PropUtils
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.core.callStaticMethod
import io.github.lingqiqi5211.ezhooktool.core.java.Constructors
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHooks
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHooks
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getIntField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNullAs
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setObjectField
import java.io.File
import java.io.FileInputStream
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.Locale
import java.util.Properties
import java.util.WeakHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference

/**
 * Hook rule to display real-time battery detail info (temperature, current, wattage) in status bar.
 */
object BatteryDetailIndicator : BaseHook() {

    private const val HOOK_TAG = "BatteryDetailIndicator"
    private const val SLOT_NAME = "battery_info"
    private const val SLOT_NETWORK_SPEED = "network_speed"
    private const val ICON_TYPE = 91
    private const val MSG_DATA_UPDATE = 100021
    private const val MSG_WORKER_TICK = 200021
    private const val MSG_WORKER_IMMEDIATE = 200022

    private const val TAG_SLOT_TEXT_ICON = "slot_text_icon"
    private const val TAG_NETWORK_SPEED_NUMBER = "network_speed_number"
    private const val TAG_NETWORK_SPEED_UNIT = "network_speed_unit"
    private const val FIELD_CONTAINER = "mContainer"
    private const val FIELD_NETWORK_SPEED_NUMBER_TEXT = "mNetworkSpeedNumberText"
    private const val FIELD_NETWORK_SPEED_UNIT_TEXT = "mNetworkSpeedUnitText"
    private const val FIELD_VISIBLE_BY_CONTROLLER = "mVisibleByController"
    private const val FIELD_TYPE = "type"
    private const val FIELD_M_TYPE = "mType"
    private const val FIELD_M_CONTEXT = "mContext"
    private const val FIELD_M_GROUP = "mGroup"
    private const val FIELD_M_CLOCK_VIEW = "mClockView"
    private const val FIELD_S_BATTERY_STATUS = "sBatteryStatus"

    private const val METHOD_SET_VISIBILITY_BY_CONTROLLER = "setVisibilityByController"
    private const val METHOD_SET_ICON = "setIcon"
    private const val METHOD_GET_SLOT_INDEX = "getSlotIndex"
    private const val METHOD_ON_CREATE_LAYOUT_PARAMS = "onCreateLayoutParams"
    private const val METHOD_SET_BLOCKED = "setBlocked"
    private const val METHOD_SET_NETWORK_SPEED = "setNetworkSpeed"
    private const val METHOD_IS_CHARGING = "isCharging"
    private const val METHOD_ADD_DARK_RECEIVER = "addDarkReceiver"

    private const val PKG_SYSTEMUI = "com.android.systemui"
    private const val PROP_POWER_SUPPLY_TEMP = "POWER_SUPPLY_TEMP"
    private const val PROP_POWER_SUPPLY_CURRENT_NOW = "POWER_SUPPLY_CURRENT_NOW"
    private const val PROP_POWER_SUPPLY_VOLTAGE_NOW = "POWER_SUPPLY_VOLTAGE_NOW"
    private const val PROP_POWER_SUPPLY_STATUS = "POWER_SUPPLY_STATUS"
    private const val BATTERY_UEVENT_PATH = "/sys/class/power_supply/battery/uevent"
    private const val BATTERY_TEMP_PATH = "/sys/class/power_supply/battery/temp"
    private const val ID_CLOCK = "clock"
    private const val STYLE_NETWORK_SPEED_NUMBER = "TextAppearance.StatusBar.NetWorkSpeedNumber"
    private const val STYLE_CLOCK = "TextAppearance.StatusBar.Clock"
    private const val CLASS_MIUI_CONFIGS = "com.miui.utils.configs.MiuiConfigs"
    private const val PROP_MI_FONT_PATH = "ro.miui.ui.font.mi_font_path"
    private const val DEFAULT_MISANS_FONT_PATH = "/system/fonts/MiSansVF.ttf"
    private const val FONT_MIPRO_BOLD = "mipro-bold"
    private const val FONT_MIPRO_MEDIUM = "mipro-medium"
    private const val FONT_MISANS = "misans"
    private const val UNIT_CELSIUS = "℃"
    private const val UNIT_WATT = "W"
    private const val UNIT_MA = "mA"
    private const val UNIT_A = "A"
    private const val KEY_TEMP_SOURCE = "system_ui_statusbar_battery_detail_temp_source"
    private const val KEY_CUSTOM_TEMP_PATH = "system_ui_statusbar_battery_detail_custom_temp_path"
    private const val KEY_POSITIVE = "system_ui_statusbar_battery_detail_positive"
    private const val KEY_WATT_POSITIVE = "system_ui_statusbar_battery_detail_watt_positive"

    private const val STATE_BATTERY_VIEWS = "BatteryDetailIndicator.views"

    private val initialStyle by lazy {
        BatteryDetailStyle.read(
            { PrefsBridge.getBoolean(it) },
            { key, default -> PrefsBridge.getInt(key, default) },
            { key, default -> PrefsBridge.getStringAsInt(key, default) },
            { key, default -> PrefsBridge.getString(key, if (liveFormatting) default else "") }
        )
    }
    @Volatile private var liveStyle: BatteryDetailStyle? = null
    private val style get() = liveStyle ?: initialStyle
    private val liveFormatting by lazy { isMoreHyperOSVersion(4f) }
    @Volatile private var observedPrefs: SharedPreferences? = null

    private val isBatteryAtRight by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_battery_detail_at_right", true)
    }
    private val textIconTagId = getFakeResId("battery_text_icon_tag")
    private val pendingClearBlurTagId = getFakeResId("battery_pending_clear_blur_tag")
    private val nonZeroBlurTagId = getFakeResId("battery_nonzero_blur_tag")
    private val controllerVisTagId = getFakeResId("battery_controller_vis_tag")
    private val attachListenerTagId = getFakeResId("battery_attach_listener_tag")
    private val mStatusbarTextIcons = CopyOnWriteArrayList<View>()
    @Volatile private var lastCcExpansionProgress = 0f
    private val dirtyStatusbarViews = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val visibilitySyncCallback = Runnable { flushDirtyStatusbarViews() }
    private val clockCache = Collections.synchronizedMap(WeakHashMap<View, WeakReference<TextView>>())
    @Volatile private var cachedClockId = -1
    @Volatile private var screenListenerRegistered = false
    @Volatile var isCreatingCustomIcon = false

    private var nsvSetVisByControllerMethod: Method? = null
    private var nsvNumberField: Field? = null
    private var nsvNumberTextField: Field? = null
    private var nsvUnitTextField: Field? = null
    private var nsvHelperField: Field? = null
    private var nsvGetBlurRadiusMethod: Method? = null
    private var nsvSetBlurRadiusMethod: Method? = null
    private var viewGetRenderEffectMethod: Method? = null
    @Volatile private var helperBlurRadiusField: Field? = null

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    @Volatile private var mainHandler: Handler? = null
    private val pendingSample = AtomicReference<TextIconInfo?>()
    @Volatile private var lastTextIconInfo: TextIconInfo? = null

    private val frameTickListener = object : StatusBarRefreshClock.FrameTickListener {
        override fun getIntervalMs(): Long {
            return if (mStatusbarTextIcons.isNotEmpty()) style.intervalMs else 0L
        }

        override fun onFrameTick(nowMs: Long, alignedBoundaryMs: Long) {
            val ready = pendingSample.getAndSet(null)
            if (ready != null) {
                updateStatusbarViews(ready)
            } else {
                flushDirtyStatusbarViews()
            }
        }
    }

    private val screenStateListener = object : StatusBarRefreshClock.ScreenStateListener {
        override fun onScreenOn() {
            workerHandler?.let { handler ->
                handler.removeMessages(MSG_WORKER_TICK)
                handler.removeMessages(MSG_WORKER_IMMEDIATE)
                handler.sendEmptyMessage(MSG_WORKER_IMMEDIATE)
            }
        }

        override fun onScreenOff() {
            pendingSample.set(null)
            workerHandler?.removeMessages(MSG_WORKER_TICK)
            workerHandler?.removeMessages(MSG_WORKER_IMMEDIATE)
        }
    }

    private data class TextIconInfo(
        val style: BatteryDetailStyle,
        val iconShow: Boolean,
        val iconText: String
    )

    override fun init() {
        val nsvCls = loadClassOrNull("com.android.systemui.statusbar.views.NetworkSpeedView", lpparam.classLoader)
        if (nsvCls == null) {
            XposedLog.e(HOOK_TAG, lpparam.packageName, "NetworkSpeedView class not found")
            return
        }

        setupNetworkSpeedViewHooks(nsvCls)

        if (isBatteryAtRight) {
            RightSideHookHelper.setup(nsvCls)
        } else {
            LeftSideHookHelper.setup(nsvCls)
        }

        setupControlCenterVisibilitySync()
        restoreTrackedViewsAfterHotReload()
        startDataCollection()
        setupHotReloadCleanup()
    }

    private fun setupControlCenterVisibilitySync() {
        loadClassOrNull(
            "com.android.systemui.controlcenter.shade.ControlCenterHeaderExpandController\$controlCenterCallback\$1",
            lpparam.classLoader
        )?.let { ccCbCls ->
            runCatching {
                ccCbCls.declaredMethods.filter {
                    it.name == "onExpansionChanged" && it.parameterCount == 1
                }.createAfterHooks { param ->
                    val progress = param.args[0] as? Float ?: return@createAfterHooks
                    val prev = lastCcExpansionProgress
                    lastCcExpansionProgress = progress
                    if ((prev <= 0.001f && progress > 0.001f) || (prev < 0.999f && progress >= 0.999f)) {
                        flushDirtyStatusbarViews()
                    }
                }
            }
        }
    }

    private fun trackStatusbarView(view: View) {
        val resumeTicks = screenListenerRegistered && mStatusbarTextIcons.isEmpty()
        if (!mStatusbarTextIcons.contains(view)) {
            mStatusbarTextIcons.add(view)
        }
        ensureAttachSyncListener(view)
        ensureScreenTracking(view.context)
        // An empty group can leave the shared ticker idle while this listener stays registered.
        if (resumeTicks) StatusBarRefreshClock.rescheduleFrameTickListener(frameTickListener)
        val latest = lastTextIconInfo
        if (latest != null) {
            applyTextIconInfoToView(view, latest)
            if (!StatusBarRefreshClock.isParentAlphaVisible(view)) {
                dirtyStatusbarViews.add(view)
            } else {
                dirtyStatusbarViews.remove(view)
            }
        } else {
            dirtyStatusbarViews.add(view)
            if (StatusBarRefreshClock.isScreenInteractive(view.context)) {
                workerHandler?.let { handler ->
                    if (!handler.hasMessages(MSG_WORKER_IMMEDIATE)) {
                        handler.sendEmptyMessage(MSG_WORKER_IMMEDIATE)
                    }
                }
            }
        }
        persistTrackedViews()
    }

    private fun ensureAttachSyncListener(view: View) {
        if (view.getTag(attachListenerTagId) != null) return
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                val latest = lastTextIconInfo ?: return
                val initialized = v.getTag(controllerVisTagId) != null &&
                    (!latest.iconShow || !getNumberTextView(v)?.text.isNullOrEmpty())
                if (!initialized || dirtyStatusbarViews.contains(v)) {
                    applyTextIconInfoToView(v, latest)
                    if (StatusBarRefreshClock.isParentAlphaVisible(v)) {
                        dirtyStatusbarViews.remove(v)
                    } else {
                        dirtyStatusbarViews.add(v)
                    }
                }
            }

            override fun onViewDetachedFromWindow(v: View) {}
        }
        view.setTag(attachListenerTagId, listener)
        view.addOnAttachStateChangeListener(listener)
    }

    private fun removeAttachSyncListener(view: View) {
        val listener = view.getTag(attachListenerTagId) as? View.OnAttachStateChangeListener ?: return
        view.removeOnAttachStateChangeListener(listener)
        view.setTag(attachListenerTagId, null)
    }

    private fun untrackViewsInGroup(group: ViewGroup?) {
        if (group == null) return
        var removed = false
        for (tv in mStatusbarTextIcons) {
            if (tv.parent === group) {
                removeAttachSyncListener(tv)
                mStatusbarTextIcons.remove(tv)
                dirtyStatusbarViews.remove(tv)
                removed = true
            }
        }
        if (removed) {
            persistTrackedViews()
        }
    }

    private fun persistTrackedViews() {
        val refs = ArrayList<WeakReference<View>>(mStatusbarTextIcons.size)
        for (v in mStatusbarTextIcons) {
            refs.add(WeakReference(v))
        }
        putHotReloadRuntimeState(STATE_BATTERY_VIEWS, refs)
    }

    @Suppress("UNCHECKED_CAST")
    private fun restoreTrackedViewsAfterHotReload() {
        val saved = getHotReloadRuntimeState(STATE_BATTERY_VIEWS, ArrayList::class.java) as? List<*> ?: return
        for (item in saved) {
            val view = (item as? WeakReference<*>)?.get() as? View ?: continue
            if (!mStatusbarTextIcons.contains(view)) {
                mStatusbarTextIcons.add(view)
            }
            ensureScreenTracking(view.context)
            view.post {
                if (!mStatusbarTextIcons.contains(view)) return@post
                ensureAttachSyncListener(view)
                val lp = view.layoutParams ?: LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
                view.layoutParams = lp
                getNumberTextView(view)?.let { num ->
                    val nlp = num.layoutParams
                    if (nlp != null && nlp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
                        nlp.width = ViewGroup.LayoutParams.WRAP_CONTENT
                        num.layoutParams = nlp
                    }
                }
                ViewHelper.initStatusbarTextIcon(view.context, lp, view, isBatteryAtRight)
            }
        }
    }

    @Synchronized
    private fun ensureScreenTracking(context: Context?) {
        if (screenListenerRegistered || context == null) return
        screenListenerRegistered = true
        StatusBarRefreshClock.registerScreenListener(context, screenStateListener)
        StatusBarRefreshClock.registerFrameTickListener(context, frameTickListener)
        StatusBarRefreshClock.registerVisibilitySyncCallback(visibilitySyncCallback)
    }

    // Remote callbacks may hold a listener lock. Re-read the committed style
    // and modify attached views on the main looper, never in that callback.
    private val refreshStyle = Runnable {
        val source = observedPrefs ?: return@Runnable
        val previous = style
        val next = runCatching {
            if (liveFormatting) {
                if (source !== PrefsBridge.getSharedPreferences()) return@Runnable
                BatteryDetailStyle.fromSnapshot(source.all)
            } else {
                // Earlier systems only support live changes to these four readings.
                previous.withLegacyReadings()
            }
        }.getOrNull() ?: return@Runnable
        if (next == previous || source !== observedPrefs) return@Runnable
        liveStyle = next
        pendingSample.set(null)
        lastTextIconInfo = null
        mainHandler?.removeMessages(MSG_DATA_UPDATE)
        if (next.intervalMs != previous.intervalMs) {
            StatusBarRefreshClock.rescheduleFrameTickListener(frameTickListener)
        }
        if (next.needsLayout(previous)) {
            for (view in mStatusbarTextIcons) {
                val params = view.layoutParams ?: continue
                runCatching {
                    ViewHelper.initStatusbarTextIcon(view.context, params, view, isBatteryAtRight)
                    view.requestLayout()
                }
            }
        }
        workerHandler?.let {
            it.removeMessages(MSG_WORKER_IMMEDIATE)
            it.sendEmptyMessage(MSG_WORKER_IMMEDIATE)
        }
    }

    private fun BatteryDetailStyle.withLegacyReadings() = copy(
        tempSource = PrefsBridge.getStringAsInt(KEY_TEMP_SOURCE, 0),
        customTempPath = PrefsBridge.getString(KEY_CUSTOM_TEMP_PATH, ""),
        positive = PrefsBridge.getBoolean(KEY_POSITIVE),
        wattPositive = PrefsBridge.getBoolean(KEY_WATT_POSITIVE)
    )

    // Pin the sensor, path and both signs to the same revision as the layout.
    // A worker finishing an older sample is rejected by updateStatusbarViews.
    private val prefChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (liveFormatting) {
            if (!BatteryDetailStyle.observes(key)) return@OnSharedPreferenceChangeListener
        } else {
            when (key?.removePrefix("prefs_key_")) {
                KEY_TEMP_SOURCE, KEY_CUSTOM_TEMP_PATH, KEY_POSITIVE, KEY_WATT_POSITIVE -> Unit
                else -> return@OnSharedPreferenceChangeListener
            }
        }
        mainHandler?.let {
            it.removeCallbacks(refreshStyle)
            it.post(refreshStyle)
        }
    }

    private fun setupHotReloadCleanup() {
        registerHotReloadCleanup {
            StatusBarRefreshClock.unregisterScreenListener(screenStateListener)
            StatusBarRefreshClock.unregisterFrameTickListener(frameTickListener)
            StatusBarRefreshClock.unregisterVisibilitySyncCallback(visibilitySyncCallback)
            dirtyStatusbarViews.clear()
            pendingSample.set(null)
            screenListenerRegistered = false
            runCatching {
                val owner = observedPrefs
                observedPrefs = null
                owner?.unregisterOnSharedPreferenceChangeListener(prefChangeListener)
            }
            workerHandler?.removeCallbacksAndMessages(null)
            workerThread?.quitSafely()
            workerThread = null
            workerHandler = null
            mainHandler?.removeCallbacksAndMessages(null)
            mainHandler = null
            liveStyle = null
            lastTextIconInfo = null
            nsvSetVisByControllerMethod = null
            nsvNumberField = null
            nsvNumberTextField = null
            nsvUnitTextField = null
            nsvHelperField = null
            nsvGetBlurRadiusMethod = null
            nsvSetBlurRadiusMethod = null
            viewGetRenderEffectMethod = null
            helperBlurRadiusField = null
            mStatusbarTextIcons.forEach(::removeAttachSyncListener)
            mStatusbarTextIcons.clear()
            clockCache.clear()
            cachedClockId = -1
        }
    }

    private fun findFieldInHierarchy(cls: Class<*>, name: String): Field? {
        var c: Class<*>? = cls
        while (c != null && c != Any::class.java) {
            try {
                return c.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                c = c.superclass
            }
        }
        return null
    }

    private fun findMethodInHierarchy(cls: Class<*>, name: String, vararg params: Class<*>): Method? {
        var c: Class<*>? = cls
        while (c != null && c != Any::class.java) {
            try {
                return c.getDeclaredMethod(name, *params).apply { isAccessible = true }
            } catch (_: NoSuchMethodException) {
                c = c.superclass
            }
        }
        return null
    }

    private fun resolveNetworkSpeedViewReflection(nsvCls: Class<*>) {
        nsvSetVisByControllerMethod = findMethodInHierarchy(nsvCls, METHOD_SET_VISIBILITY_BY_CONTROLLER, Boolean::class.javaPrimitiveType!!)
        nsvNumberField = findFieldInHierarchy(nsvCls, "mNetworkSpeedNumber")
        nsvNumberTextField = findFieldInHierarchy(nsvCls, FIELD_NETWORK_SPEED_NUMBER_TEXT)
        nsvUnitTextField = findFieldInHierarchy(nsvCls, FIELD_NETWORK_SPEED_UNIT_TEXT)
        nsvHelperField = findFieldInHierarchy(nsvCls, "mHelper")
        nsvGetBlurRadiusMethod = findMethodInHierarchy(nsvCls, "getBlurRadius")
        nsvSetBlurRadiusMethod = findMethodInHierarchy(nsvCls, "setBlurRadius", Int::class.javaPrimitiveType!!)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            viewGetRenderEffectMethod = findMethodInHierarchy(View::class.java, "getRenderEffect")
        }
    }

    private fun getNumberTextView(view: View): TextView? {
        val f = nsvNumberTextField
        if (f != null) {
            return runCatching { f.get(view) as? TextView }.getOrNull() ?: (view as? TextView)
        }
        return view.getObjectFieldOrNullAs<TextView>(FIELD_NETWORK_SPEED_NUMBER_TEXT) ?: (view as? TextView)
    }

    private fun getUnitTextView(view: View): View? {
        val f = nsvUnitTextField
        if (f != null) {
            return runCatching { f.get(view) as? View }.getOrNull()
        }
        return view.getObjectFieldOrNullAs<View>(FIELD_NETWORK_SPEED_UNIT_TEXT)
    }

    private fun setupNetworkSpeedViewHooks(nsvCls: Class<*>) {
        resolveNetworkSpeedViewReflection(nsvCls)

        runCatching {
            nsvCls.declaredMethods.filter { it.name == "getSlot" && it.parameterCount == 0 }.createBeforeHooks { param ->
                val nsView = param.thisObject as? View
                if (nsView != null && ViewHelper.isCustomTextIcon(nsView)) {
                    param.result = SLOT_NAME
                }
            }
        }.onFailure {
            XposedLog.e(HOOK_TAG, lpparam.packageName, "Failed to hook NetworkSpeedView.getSlot: ${it.message}")
        }

        runCatching {
            nsvCls.declaredMethods.filter { it.name == "setVisibleState" }.createAfterHooks { param ->
                val nsView = param.thisObject as? View
                if (nsView != null && ViewHelper.isCustomTextIcon(nsView)) {
                    val state = param.args[0] as? Int ?: 0
                    val visible = state != 2
                    val container = nsView.getObjectFieldOrNullAs<View>(FIELD_CONTAINER)
                    val number = getNumberTextView(nsView)
                    if (visible) {
                        if (container != null && container.visibility != View.VISIBLE) {
                            container.visibility = View.VISIBLE
                        }
                        if (number != null && number.visibility != View.VISIBLE) {
                            number.visibility = View.VISIBLE
                        }
                        lastTextIconInfo?.let { applyTextIconInfoToView(nsView, it) }
                    }
                    if (visible && nsView.alpha >= 0.99f) {
                        clearBlurEffect(nsView, number)
                    }
                }
            }
        }.onFailure {
            XposedLog.e(HOOK_TAG, lpparam.packageName, "Failed to hook NetworkSpeedView.setVisibleState: ${it.message}")
        }

        runCatching {
            nsvCls.declaredMethods.filter { it.name == "updateNetworkSpeed" && it.parameterCount == 0 }.createBeforeHooks { param ->
                val nsView = param.thisObject as? View ?: return@createBeforeHooks
                if (!ViewHelper.isCustomTextIcon(nsView)) return@createBeforeHooks
                val number = getNumberTextView(nsView)
                val targetText = runCatching { nsvNumberField?.get(nsView) as? CharSequence }.getOrNull()
                    ?: (nsView.getObjectFieldOrNull("mNetworkSpeedNumber") as? CharSequence)
                    ?: ""
                if (number != null) {
                    StatusBarRefreshClock.setTextPreservingLayout(number, targetText)
                }
                param.result = null
            }
        }

        runCatching {
            nsvCls.declaredMethods.filter { it.name == "setBlurRadius" && it.parameterCount == 1 }.createAfterHooks { param ->
                val nsView = param.thisObject as? View
                if (nsView != null && ViewHelper.isCustomTextIcon(nsView)) {
                    val radius = param.args[0] as? Int ?: 0
                    if (radius != 0) {
                        nsView.setTag(nonZeroBlurTagId, true)
                    } else if (nsView.width == 0 || nsView.height == 0) {
                        nsView.setTag(pendingClearBlurTagId, true)
                    } else {
                        nsView.setTag(pendingClearBlurTagId, null)
                        nsView.setTag(nonZeroBlurTagId, null)
                    }
                }
            }
        }

        runCatching {
            nsvCls.declaredMethods.filter {
                it.name in listOf("onDensityOrFontScaleChanged", "onMiuiThemeChanged") || it.name.startsWith("updateResources")
            }.createAfterHooks { param ->
                val nsView = param.thisObject as? View
                if (nsView != null && ViewHelper.isCustomTextIcon(nsView)) {
                    val lp = nsView.layoutParams ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    ViewHelper.initStatusbarTextIcon(nsView.context, lp, nsView, isBatteryAtRight)
                }
            }
        }

        runCatching {
            nsvCls.declaredMethods.filter {
                it.name in listOf("onDarkChanged", "onLightDarkTintChanged", "onDarkChangedWithContrast")
            }.createAfterHooks { param ->
                val nsView = param.thisObject as? View
                if (nsView != null && ViewHelper.isCustomTextIcon(nsView) && !isBatteryAtRight) {
                    syncColorWithClock(nsView)
                }
            }
        }
    }

    private fun syncColorWithClock(iconView: View, clockView: TextView? = null) {
        val clock = clockView ?: findCachedClock(iconView)
        val number = getNumberTextView(iconView)
        if (number != null && clock != null) {
            val colors = clock.textColors
            if (colors != null && number.currentTextColor != clock.currentTextColor) {
                number.setTextColor(colors)
            }
            // Sync alpha to match clock's transparency state (fixes lock screen depth effect washout)
            val clockAlpha = clock.alpha
            if (Math.abs(iconView.alpha - clockAlpha) > 0.01f) {
                iconView.alpha = clockAlpha
            }
        }
    }

    private fun findCachedClock(iconView: View): TextView? {
        val container = iconView.parent as? ViewGroup
        val root = iconView.rootView as? ViewGroup
        if (container == null && root == null) return null
        val res = (container ?: root)!!.resources
        synchronized(clockCache) {
            clockCache[iconView]?.get()?.let { cached ->
                if (cached.parent != null && (cached.parent === container || (root != null && cached.rootView === root))) {
                    return cached
                }
                clockCache.remove(iconView)
            }

            if (cachedClockId == -1) {
                cachedClockId = res.getIdentifier(ID_CLOCK, "id", PKG_SYSTEMUI)
            }
            val clock = if (cachedClockId != 0) {
                container?.findViewById<TextView>(cachedClockId)
                    ?: root?.findViewById<TextView>(cachedClockId)
            } else {
                null
            }
            if (clock != null) {
                clockCache[iconView] = WeakReference(clock)
            }
            return clock
        }
    }

    private fun reapplyNetworkSpeedTint(iconView: View): Boolean {
        val lightColor = runCatching { iconView.getIntField("mLightColor") }.getOrDefault(0)
        val darkColor = runCatching { iconView.getIntField("mDarkColor") }.getOrDefault(0)
        if (lightColor == 0 && darkColor == 0) return false
        val areas = iconView.getObjectFieldOrNull("mAreas")
        val darkIntensity = runCatching { iconView.getObjectFieldOrNull("mDarkIntensity") as? Float }.getOrNull() ?: 0f
        val tint = runCatching { iconView.getIntField("mTint") }.getOrDefault(0)
        return runCatching {
            iconView.callMethod("onDarkChanged", areas, darkIntensity, tint)
            true
        }.getOrDefault(false)
    }

    private fun startDataCollection() {
        if (!liveFormatting) liveStyle = initialStyle.withLegacyReadings()
        mainHandler = object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                if (msg.what == MSG_DATA_UPDATE) {
                    val tii = msg.obj as? TextIconInfo
                    if (tii != null) {
                        updateStatusbarViews(tii)
                    }
                }
            }
        }

        val thread = HandlerThread("BatteryDetailWorker").apply { start() }
        workerThread = thread
        val handler = BatteryWorkerHandler(thread.looper)
        workerHandler = handler
        runCatching {
            val prefs = PrefsBridge.getSharedPreferences() ?: return@runCatching
            observedPrefs = prefs
            prefs.registerOnSharedPreferenceChangeListener(prefChangeListener)
            if (liveFormatting) mainHandler?.post(refreshStyle)
        }
        val existingCtx = mStatusbarTextIcons.firstOrNull()?.context
        if (existingCtx != null) {
            ensureScreenTracking(existingCtx)
        }
        if (StatusBarRefreshClock.isScreenInteractive(existingCtx)) {
            handler.sendEmptyMessage(MSG_WORKER_IMMEDIATE)
        }
    }

    private fun clearBlurEffect(iconView: View, numberView: View?) {
        val pendingClear = iconView.getTag(pendingClearBlurTagId) == true
        val hasBlur = iconView.getTag(nonZeroBlurTagId) == true
        if (!pendingClear && !hasBlur) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val getEffect = viewGetRenderEffectMethod
            if (getEffect != null) {
                runCatching {
                    if (getEffect.invoke(iconView) != null) {
                        iconView.setRenderEffect(null)
                    }
                }
                if (numberView != null) {
                    runCatching {
                        if (getEffect.invoke(numberView) != null) {
                            numberView.setRenderEffect(null)
                        }
                    }
                }
            }
        }
        if (iconView.width > 0 && iconView.height > 0) {
            val helper = runCatching { nsvHelperField?.get(iconView) }.getOrNull()
            val currentRadius = runCatching { nsvGetBlurRadiusMethod?.invoke(iconView) as? Int }.getOrNull()
                ?: runCatching {
                    if (helper != null) {
                        var hf = helperBlurRadiusField
                        if (hf == null) {
                            hf = findFieldInHierarchy(helper.javaClass, "blurRadius")
                            helperBlurRadiusField = hf
                        }
                        hf?.getInt(helper)
                    } else null
                }.getOrNull()
                ?: 0
            if (currentRadius != 0 || pendingClear) {
                if (currentRadius == 0 && helper != null) {
                    runCatching {
                        var hf = helperBlurRadiusField
                        if (hf == null) {
                            hf = findFieldInHierarchy(helper.javaClass, "blurRadius")
                            helperBlurRadiusField = hf
                        }
                        hf?.setInt(helper, -1)
                    }
                }
                runCatching {
                    val setBlur = nsvSetBlurRadiusMethod
                    if (setBlur != null) {
                        setBlur.invoke(iconView, 0)
                    } else {
                        iconView.callMethod("setBlurRadius", 0)
                    }
                }
                iconView.setTag(pendingClearBlurTagId, null)
                iconView.setTag(nonZeroBlurTagId, null)
            } else {
                iconView.setTag(nonZeroBlurTagId, null)
            }
        }
    }

    private fun updateStatusbarViews(tii: TextIconInfo) {
        // A sample in flight during a switch belongs to the previous style.
        if (tii.style !== style) return
        lastTextIconInfo = tii
        for (tv in mStatusbarTextIcons) {
            val visibleNow = StatusBarRefreshClock.isParentAlphaVisible(tv)
            val initialized = tv.getTag(controllerVisTagId) != null &&
                (!tii.iconShow || !getNumberTextView(tv)?.text.isNullOrEmpty())
            if (!visibleNow) {
                dirtyStatusbarViews.add(tv)
                if (!initialized) {
                    applyTextIconInfoToView(tv, tii)
                }
                continue
            }
            dirtyStatusbarViews.remove(tv)
            applyTextIconInfoToView(tv, tii)
        }
    }

    private fun flushDirtyStatusbarViews() {
        val latest = lastTextIconInfo ?: return
        if (dirtyStatusbarViews.isEmpty()) return
        for (tv in mStatusbarTextIcons) {
            if (!dirtyStatusbarViews.contains(tv)) continue
            if (!StatusBarRefreshClock.isParentAlphaVisible(tv)) continue
            dirtyStatusbarViews.remove(tv)
            applyTextIconInfoToView(tv, latest)
        }
    }

    private fun applyTextIconInfoToView(tv: View, tii: TextIconInfo) {
        val lastVis = tv.getTag(controllerVisTagId) as? Boolean
        if (lastVis != tii.iconShow || (tv.visibility == View.VISIBLE) != tii.iconShow) {
            tv.setTag(controllerVisTagId, tii.iconShow)
            val setVis = nsvSetVisByControllerMethod
            if (setVis != null) {
                runCatching { setVis.invoke(tv, tii.iconShow) }
                    .onFailure { tv.visibility = if (tii.iconShow) View.VISIBLE else View.GONE }
            } else {
                runCatching { tv.callMethod(METHOD_SET_VISIBILITY_BY_CONTROLLER, tii.iconShow) }
                    .onFailure { tv.visibility = if (tii.iconShow) View.VISIBLE else View.GONE }
            }
        }
        if (tii.iconShow) {
            val number = getNumberTextView(tv)
            if (number != null) {
                if (tii.style.fixedWidth <= 10) {
                    val tvLp = tv.layoutParams
                    if (tvLp != null && tvLp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
                        tvLp.width = ViewGroup.LayoutParams.WRAP_CONTENT
                        tv.layoutParams = tvLp
                    }
                    val container = number.parent as? View
                    if (container != null && container !== tv) {
                        val cLp = container.layoutParams
                        if (cLp != null && cLp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
                            cLp.width = ViewGroup.LayoutParams.WRAP_CONTENT
                            container.layoutParams = cLp
                        }
                    }
                    val nLp = number.layoutParams
                    if (nLp != null && nLp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
                        nLp.width = ViewGroup.LayoutParams.WRAP_CONTENT
                        number.layoutParams = nLp
                    }
                }
                if (!TextUtils.equals(number.text, tii.iconText)) {
                    runCatching { nsvNumberField?.set(tv, tii.iconText) }
                    StatusBarRefreshClock.setTextPreservingLayout(number, tii.iconText)
                }
            }
            if (!isBatteryAtRight) {
                syncColorWithClock(tv)
            }
            if (tv.visibility == View.VISIBLE && tv.alpha >= 0.99f) {
                clearBlurEffect(tv, number)
            }
        }
    }

    private object RightSideHookHelper {
        @Volatile private var layoutSyncResolved = false
        private var getViewStateMethod: Method? = null
        private var resetToTranslationXMethod: Method? = null
        private var stateTranslationXField: Field? = null
        private var stateVisibleStateField: Field? = null
        private var txAnimTag = 0
        private var alphaAnimTag = 0
        private var scaleXAnimTag = 0
        private var blurAnimTag = 0

        fun setup(nsvCls: Class<*>) {
            setupStatusBarIconList()
            setupNetworkSpeedController()
            setupStatusBarIconControllerImpl()
            setupIconManager(nsvCls)
            setupStatusIconContainerLayoutSync()
        }

        private fun resolveLayoutSyncReflection() {
            if (layoutSyncResolved) return
            layoutSyncResolved = true
            runCatching {
                val companionCls = loadClassOrNull(
                    "com.android.systemui.statusbar.views.MiuiStatusIconContainer\$Companion",
                    lpparam.classLoader
                )
                getViewStateMethod = companionCls?.declaredMethods?.firstOrNull { method ->
                    method.parameterCount == 1 &&
                        method.parameterTypes[0] == View::class.java &&
                        (method.name.contains("getViewStateFromChild") || method.returnType.name.endsWith("NewStatusIconState"))
                }?.apply { isAccessible = true }
            }
            runCatching {
                val folmeStateCls = loadClassOrNull(
                    "com.android.systemui.statusbar.anim.MiuiStatusBarFolmeViewState",
                    lpparam.classLoader
                )
                stateTranslationXField = folmeStateCls?.getDeclaredField("translationX")?.apply { isAccessible = true }
                resetToTranslationXMethod = folmeStateCls?.getDeclaredMethod(
                    "resetToTranslationX",
                    Float::class.javaPrimitiveType,
                    View::class.java
                )?.apply { isAccessible = true }
            }
            runCatching {
                val newStateCls = loadClassOrNull(
                    "com.android.systemui.statusbar.views.NewStatusIconState",
                    lpparam.classLoader
                )
                stateVisibleStateField = newStateCls?.getDeclaredField("visibleState")?.apply { isAccessible = true }
            }
            runCatching {
                val propCompanionCls = loadClassOrNull(
                    "com.android.systemui.statusbar.anim.FolmeAnimatableProperty\$Companion",
                    lpparam.classLoader
                )
                if (propCompanionCls != null) {
                    fun readTag(fieldName: String): Int {
                        val prop = runCatching { propCompanionCls.getDeclaredField(fieldName).apply { isAccessible = true }.get(null) }.getOrNull()
                        return runCatching { prop?.getIntField("animatorTag") ?: 0 }.getOrDefault(0)
                    }
                    txAnimTag = readTag("TRANSLATION_X")
                    alphaAnimTag = readTag("ALPHA")
                    scaleXAnimTag = readTag("SCALE_X")
                    blurAnimTag = readTag("BLUR")
                }
            }
        }

        private fun hasAnyFolmeAnim(view: View): Boolean {
            return (txAnimTag != 0 && view.getTag(txAnimTag) != null) ||
                (alphaAnimTag != 0 && view.getTag(alphaAnimTag) != null) ||
                (scaleXAnimTag != 0 && view.getTag(scaleXAnimTag) != null) ||
                (blurAnimTag != 0 && view.getTag(blurAnimTag) != null)
        }

        private fun snapTranslationX(view: View, targetTx: Float) {
            val delta = targetTx - view.translationX
            val resetMethod = resetToTranslationXMethod
            if (resetMethod != null) {
                runCatching { resetMethod.invoke(null, delta, view) }
            }
            if (txAnimTag != 0 && view.getTag(txAnimTag) != null) {
                view.setTag(txAnimTag, null)
            }
            if (Math.abs(view.translationX - targetTx) > 0.5f) {
                view.translationX = targetTx
            }
        }

        private fun setupStatusIconContainerLayoutSync() {
            val containerCls = loadClassOrNull(
                "com.android.systemui.statusbar.views.MiuiStatusIconContainer",
                lpparam.classLoader
            ) ?: return

            resolveLayoutSyncReflection()

            runCatching {
                containerCls.declaredMethods.filter {
                    it.name == "onLayout" && it.parameterCount == 5
                }.createAfterHooks { param ->
                    val container = param.thisObject as? ViewGroup ?: return@createAfterHooks
                    val childCount = container.childCount
                    if (childCount <= 1) return@createAfterHooks

                    var battIndex = -1
                    var battView: View? = null
                    for (i in 0 until childCount) {
                        val child = container.getChildAt(i)
                        if (child != null && ViewHelper.isCustomTextIcon(child)) {
                            battIndex = i
                            battView = child
                            break
                        }
                    }
                    if (battView == null || battView.visibility != View.VISIBLE || battView.width <= 0) {
                        return@createAfterHooks
                    }

                    // Do not interfere while the battery indicator itself is appearing/disappearing/island-blurring
                    if ((alphaAnimTag != 0 && battView.getTag(alphaAnimTag) != null) ||
                        (scaleXAnimTag != 0 && battView.getTag(scaleXAnimTag) != null) ||
                        (blurAnimTag != 0 && battView.getTag(blurAnimTag) != null)
                    ) {
                        return@createAfterHooks
                    }

                    val battState = runCatching { getViewStateMethod?.invoke(null, battView) }.getOrNull()
                        ?: return@createAfterHooks
                    val battVis = runCatching { stateVisibleStateField?.getInt(battState) ?: 0 }.getOrDefault(0)
                    if (battVis == 2) return@createAfterHooks

                    val targetTx = runCatching { stateTranslationXField?.getFloat(battState) }.getOrNull()
                        ?: return@createAfterHooks
                    val currentTx = battView.translationX
                    val hasTxAnim = txAnimTag != 0 && battView.getTag(txAnimTag) != null
                    if (!hasTxAnim && Math.abs(targetTx - currentTx) <= 0.5f) {
                        return@createAfterHooks
                    }

                    var anyRightAnimating = false
                    var nearestRightNeighbor: View? = null
                    for (j in (battIndex + 1) until childCount) {
                        val sibling = container.getChildAt(j) ?: continue
                        if (hasAnyFolmeAnim(sibling)) {
                            anyRightAnimating = true
                        }
                        if (nearestRightNeighbor == null &&
                            sibling.visibility == View.VISIBLE &&
                            sibling.width > 0 &&
                            sibling.alpha >= 0.5f
                        ) {
                            val sibState = runCatching { getViewStateMethod?.invoke(null, sibling) }.getOrNull()
                            val sibVis = if (sibState != null) {
                                runCatching { stateVisibleStateField?.getInt(sibState) ?: 0 }.getOrDefault(0)
                            } else {
                                0
                            }
                            if (sibVis != 2) {
                                nearestRightNeighbor = sibling
                            }
                        }
                    }

                    val isOverlappingNeighbor = if (nearestRightNeighbor != null) {
                        if (container.layoutDirection == View.LAYOUT_DIRECTION_RTL) {
                            currentTx < nearestRightNeighbor.translationX + nearestRightNeighbor.width - 0.5f &&
                                targetTx > currentTx
                        } else {
                            currentTx + battView.width > nearestRightNeighbor.translationX + 0.5f &&
                                targetTx < currentTx
                        }
                    } else {
                        false
                    }

                    // If no right-side sibling is animating, the layout shift came from a sibling's
                    // immediate width change (e.g., NetworkSpeedView widening/shrinking). Snap in lockstep
                    // instead of lagging behind in a Folme MOVE spring, preventing text overlap/ghosting.
                    if (!anyRightAnimating || isOverlappingNeighbor) {
                        snapTranslationX(battView, targetTx)
                    }
                }
            }.onFailure {
                XposedLog.e(HOOK_TAG, lpparam.packageName, "Failed to hook MiuiStatusIconContainer.onLayout: ${it.message}")
            }
        }

        private fun setupStatusBarIconList() {
            val sbiListCls = loadClassOrNull("com.android.systemui.statusbar.phone.ui.StatusBarIconList", lpparam.classLoader)
                ?: loadClassOrNull("com.android.systemui.statusbar.phone.StatusBarIconList", lpparam.classLoader)
                ?: return

            runCatching {
                Constructors.find(sbiListCls).filter { it.parameterTypes.size == 1 && it.parameterTypes[0] == Array<String>::class.java }
                    .toList().createBeforeHooks { param ->
                        @Suppress("UNCHECKED_CAST")
                        val slots = param.args[0] as? Array<String>
                        if (slots != null) {
                            val slotList = ArrayList(slots.toList())
                            if (!slotList.contains(SLOT_NAME)) {
                                slotList.add(0, SLOT_NAME)
                                param.args[0] = slotList.toTypedArray()
                            }
                        }
                    }
            }.onFailure {
                XposedLog.e(HOOK_TAG, lpparam.packageName, "Failed to hook StatusBarIconList constructor: ${it.message}")
            }
        }

        private fun setupNetworkSpeedController() {
            val nscCls = loadClassOrNull("com.android.systemui.statusbar.policy.NetworkSpeedController", lpparam.classLoader) ?: return
            runCatching {
                Constructors.find(nscCls).toList().createAfterHooks { param ->
                    val iconController = param.thisObject.getObjectFieldOrNull("mStatusBarIconController")
                    if (iconController != null) {
                        registerIconToController(iconController)
                    }
                }
            }.onFailure {
                XposedLog.e(HOOK_TAG, lpparam.packageName, "Failed to hook NetworkSpeedController constructor: ${it.message}")
            }
        }

        private fun registerIconToController(iconController: Any) {
            runCatching {
                iconController.callMethod(METHOD_SET_ICON, null, SLOT_NAME, 0)
            }.onFailure {
                runCatching {
                    val slotIndex = iconController.callMethod(METHOD_GET_SLOT_INDEX, SLOT_NAME) as? Int ?: 0
                    val sbHolderCls = loadClassOrNull("com.android.systemui.statusbar.phone.StatusBarIconHolder", lpparam.classLoader)
                    if (sbHolderCls != null) {
                        val holder = Constructors.find(sbHolderCls).toList().firstOrNull()?.newInstance()
                        if (holder != null) {
                            runCatching { holder.setObjectField(FIELD_TYPE, ICON_TYPE) }
                            runCatching { holder.setObjectField(FIELD_M_TYPE, ICON_TYPE) }
                            iconController.callMethod(METHOD_SET_ICON, slotIndex, holder)
                        }
                    }
                }
            }
        }

        private fun setupStatusBarIconControllerImpl() {
            val sbicImplCls = loadClassOrNull("com.android.systemui.statusbar.phone.ui.StatusBarIconControllerImpl", lpparam.classLoader)
                ?: loadClassOrNull("com.android.systemui.statusbar.phone.StatusBarIconControllerImpl", lpparam.classLoader)
                ?: return

            runCatching {
                sbicImplCls.declaredMethods.filter { it.name == METHOD_SET_ICON && it.parameterCount == 2 }.createBeforeHooks { param ->
                    val slotName = param.args[0] as? String
                    if (slotName == SLOT_NAME) {
                        val iconHolder = param.args[1]
                        if (iconHolder != null) {
                            runCatching { iconHolder.setObjectField(FIELD_TYPE, ICON_TYPE) }
                            runCatching { iconHolder.setObjectField(FIELD_M_TYPE, ICON_TYPE) }
                        }
                    }
                }
            }.onFailure {
                XposedLog.e(HOOK_TAG, lpparam.packageName, "Failed to hook StatusBarIconControllerImpl.setIcon: ${it.message}")
            }

            runCatching {
                sbicImplCls.declaredMethods.filter { it.name == "addIconGroup" && it.parameterCount == 1 }.createBeforeHooks { param ->
                    val controller = param.thisObject
                    val iconList = controller.getObjectFieldOrNull("mStatusBarIconList")
                    val existingHolder = runCatching {
                        iconList?.callMethod("getIconHolder", 0, SLOT_NAME)
                    }.getOrNull() ?: runCatching {
                        iconList?.callMethod("getIconHolder", SLOT_NAME, 0)
                    }.getOrNull()
                    if (existingHolder == null) {
                        registerIconToController(controller)
                    }
                }
            }.onFailure {
                XposedLog.e(HOOK_TAG, lpparam.packageName, "Failed to hook StatusBarIconControllerImpl.addIconGroup: ${it.message}")
            }

            runCatching {
                sbicImplCls.declaredMethods.filter { it.name == "removeIconGroup" && it.parameterCount == 1 }.createBeforeHooks { param ->
                    val group = param.args[0]?.getObjectFieldOrNullAs<ViewGroup>(FIELD_M_GROUP)
                    untrackViewsInGroup(group)
                }
            }.onFailure {
                XposedLog.e(HOOK_TAG, lpparam.packageName, "Failed to hook StatusBarIconControllerImpl.removeIconGroup: ${it.message}")
            }
        }

        private fun setupIconManager(nsvCls: Class<*>) {
            val iconManagerCls = loadClassOrNull("com.android.systemui.statusbar.phone.ui.IconManager", lpparam.classLoader)
                ?: loadClassOrNull("com.android.systemui.statusbar.phone.StatusBarIconController\$IconManager", lpparam.classLoader)
                ?: return

            // OS4 inlines removeIconGroup in the home binder and QS header.
            // Release our views before either manager clears its child list.
            if (liveFormatting) {
                val dark = loadClassOrNull("com.android.systemui.statusbar.phone.ui.DarkIconManager", lpparam.classLoader)
                for (manager in listOfNotNull(iconManagerCls, dark)) {
                    runCatching {
                        manager.declaredMethods.filter {
                            it.name == "destroy" && it.parameterCount == 0 && it.returnType == Void.TYPE
                        }.createBeforeHooks { param ->
                            untrackViewsInGroup(param.thisObject.getObjectFieldOrNullAs<ViewGroup>(FIELD_M_GROUP))
                        }
                    }.onFailure {
                        XposedLog.e(HOOK_TAG, lpparam.packageName, "Failed to hook " + manager.name + ".destroy: " + it.message)
                    }
                }
            }

            runCatching {
                iconManagerCls.declaredMethods.filter { it.name == "addHolder" && it.parameterCount == 4 }.createBeforeHooks { param ->
                    val iconHolder = param.args[3]
                    if (iconHolder != null) {
                        val type = runCatching { iconHolder.getIntField(FIELD_TYPE) }
                            .getOrElse { runCatching { iconHolder.getIntField(FIELD_M_TYPE) }.getOrDefault(-1) }
                        if (type == ICON_TYPE) {
                            handleIconManagerAddHolder(nsvCls, param)
                        }
                    }
                }
            }.onFailure {
                XposedLog.e(HOOK_TAG, lpparam.packageName, "Failed to hook IconManager.addHolder: ${it.message}")
            }
        }

        private fun handleIconManagerAddHolder(nsvCls: Class<*>, param: io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam) {
            val mContext = param.thisObject.getObjectField(FIELD_M_CONTEXT) as Context
            val lp = createIconManagerLayoutParams(param.thisObject)
            val mGroup = param.thisObject.getObjectField(FIELD_M_GROUP) as ViewGroup
            val existing = mGroup.findViewWithTag<View>(TAG_SLOT_TEXT_ICON)
            if (existing != null) {
                trackStatusbarView(existing)
                param.result = existing
            } else {
                val iconView = ViewHelper.createStatusbarTextIcon(nsvCls, mContext, lp, true)
                val index = (param.args[0] as? Int ?: 0).coerceAtLeast(0).coerceAtMost(mGroup.childCount)
                mGroup.addView(iconView, index)
                trackStatusbarView(iconView)
                param.result = iconView
            }
        }

        private fun createIconManagerLayoutParams(iconManager: Any): LinearLayout.LayoutParams {
            val shapeCls = loadClassOrNull("com.android.internal.statusbar.StatusBarIcon\$Shape", lpparam.classLoader)
            if (shapeCls != null) {
                val wrapContent = runCatching {
                    shapeCls.enumConstants?.firstOrNull { (it as? Enum<*>)?.name == "WRAP_CONTENT" }
                }.getOrNull()
                if (wrapContent != null) {
                    runCatching {
                        iconManager.callMethod(METHOD_ON_CREATE_LAYOUT_PARAMS, wrapContent) as? LinearLayout.LayoutParams
                    }.getOrNull()?.let { return it }
                }
            }
            return runCatching {
                iconManager.callMethod(METHOD_ON_CREATE_LAYOUT_PARAMS) as? LinearLayout.LayoutParams
            }.getOrNull()
                ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
    }

    private object LeftSideHookHelper {
        fun setup(nsvCls: Class<*>) {
            setupCollapsedStatusBar(nsvCls)
            setupStatusBarViewController(nsvCls)
            setupSystemIconAreaVisibility()
        }

        private fun setupCollapsedStatusBar(nsvCls: Class<*>) {
            val mcsbFragmentCls = loadClassOrNull("com.android.systemui.statusbar.phone.MiuiCollapsedStatusBarFragment", lpparam.classLoader)
                ?: loadClassOrNull("com.android.systemui.statusbar.phone.CollapsedStatusBarFragment", lpparam.classLoader)
                ?: return

            runCatching {
                mcsbFragmentCls.declaredMethods.filter {
                    (it.name == "initMiuiViewsOnViewCreated" || it.name == "onViewCreated") && it.parameterCount in 1..2
                }.createAfterHooks { param ->
                    val mContext = runCatching { param.thisObject.callMethod("getContext") as? Context }.getOrNull()
                        ?: (param.args[0] as? View)?.context
                    if (mContext != null) {
                        injectToCollapsedStatusBar(nsvCls, param.thisObject, param.args[0] as? View, mContext)
                    }
                }
            }.onFailure {
                XposedLog.e(HOOK_TAG, lpparam.packageName, "Failed to hook MiuiCollapsedStatusBarFragment onViewCreated: ${it.message}")
            }
        }

        private fun setupStatusBarViewController(nsvCls: Class<*>) {
            val controllerCls = loadClassOrNull("com.android.systemui.statusbar.phone.PhoneStatusBarViewController", lpparam.classLoader)
            if (controllerCls != null) {
                runCatching {
                    controllerCls.declaredMethods.filter { it.name == "onViewAttached" && it.parameterCount == 0 }.createAfterHooks { param ->
                        val controller = param.thisObject
                        val clockView = controller.getObjectFieldOrNullAs<View>("clock")
                            ?: controller.getObjectFieldOrNullAs<View>(FIELD_M_CLOCK_VIEW)
                        val startSideContainer = controller.getObjectFieldOrNullAs<ViewGroup>("startSideContainer")
                        val darkDispatcher = controller.getObjectFieldOrNull("darkIconDispatcher")
                        val context = clockView?.context ?: startSideContainer?.context
                        if (context != null) {
                            injectToContainer(nsvCls, context, clockView, startSideContainer, darkDispatcher)
                        }
                    }
                }.onFailure {
                    XposedLog.e(HOOK_TAG, lpparam.packageName, "Failed to hook PhoneStatusBarViewController.onViewAttached: ${it.message}")
                }
            }

            val miuiStatusBarViewCls = loadClassOrNull("com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView", lpparam.classLoader)
                ?: loadClassOrNull("com.android.systemui.statusbar.phone.PhoneStatusBarView", lpparam.classLoader)
            if (miuiStatusBarViewCls != null) {
                runCatching {
                    miuiStatusBarViewCls.declaredMethods.filter {
                        (it.name == "onFinishInflate" || it.name == "onAttachedToWindow") && it.parameterCount == 0
                    }.createAfterHooks { param ->
                        val view = param.thisObject as? ViewGroup
                        if (view != null) {
                            val clockId = view.resources.getIdentifier(ID_CLOCK, "id", PKG_SYSTEMUI)
                            val clockView = if (clockId != 0) view.findViewById<View>(clockId) else null
                            val container = (clockView?.parent as? ViewGroup)
                            if (container != null) {
                                injectToContainer(nsvCls, view.context, clockView, container, null)
                            }
                        }
                    }
                }.onFailure {
                    XposedLog.e(HOOK_TAG, lpparam.packageName, "Failed to hook MiuiPhoneStatusBarView: ${it.message}")
                }
            }

            val miuiClockCls = loadClassOrNull("com.android.systemui.statusbar.views.MiuiClock", lpparam.classLoader)
                ?: loadClassOrNull("com.android.systemui.statusbar.views.MiuiStatusBarClock", lpparam.classLoader)
            if (miuiClockCls != null) {
                runCatching {
                    miuiClockCls.declaredMethods.filter {
                        it.name in listOf("setTextColor", "setTextColorDark", "updateClockColor", "onDarkChanged", "setTextDark", "updateTime")
                    }.createAfterHooks { param ->
                        val clock = param.thisObject as? TextView
                        if (clock != null) {
                            for (tv in mStatusbarTextIcons) {
                                syncColorWithClock(tv, clock)
                            }
                        }
                    }
                }
            }
        }

        private fun injectToCollapsedStatusBar(nsvCls: Class<*>, fragment: Any, rootView: View?, context: Context) {
            val clockView = fragment.getObjectFieldOrNullAs<View>(FIELD_M_CLOCK_VIEW)
                ?: rootView?.let { root ->
                    val clockId = root.resources.getIdentifier(ID_CLOCK, "id", PKG_SYSTEMUI)
                    if (clockId != 0) root.findViewById(clockId) else null
                }
            val container = clockView?.parent as? ViewGroup
            injectToContainer(nsvCls, context, clockView, container, null)
        }

        private fun injectToContainer(
            nsvCls: Class<*>,
            context: Context,
            clockView: View?,
            targetContainer: ViewGroup?,
            providedDarkDispatcher: Any?
        ) {
            val container = targetContainer ?: (clockView?.parent as? ViewGroup) ?: return
            val existing = container.findViewWithTag<View>(TAG_SLOT_TEXT_ICON)
            if (existing != null) {
                trackStatusbarView(existing)
                syncColorWithClock(existing, clockView as? TextView)
                return
            }

            val darkDispatcher = providedDarkDispatcher ?: loadClassOrNull("com.android.systemui.plugins.DarkIconDispatcher", lpparam.classLoader)?.let { darkCls ->
                loadClassOrNull("com.android.systemui.Dependency", lpparam.classLoader)?.let { depCls ->
                    runCatching { depCls.callStaticMethod("get", darkCls) }.getOrNull()
                }
            }

            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
            val iconView = ViewHelper.createStatusbarTextIcon(nsvCls, context, lp, false)
            val index = if (clockView != null) {
                (container.indexOfChild(clockView) + 1).coerceAtLeast(0).coerceAtMost(container.childCount)
            } else {
                container.childCount
            }
            container.addView(iconView, index)
            trackStatusbarView(iconView)
            syncColorWithClock(iconView, clockView as? TextView)
            if (darkDispatcher != null) {
                runCatching { darkDispatcher.callMethod(METHOD_ADD_DARK_RECEIVER, iconView) }
            }
        }

        private fun setupSystemIconAreaVisibility() {
            val mcsbFragmentCls = loadClassOrNull("com.android.systemui.statusbar.phone.MiuiCollapsedStatusBarFragment", lpparam.classLoader)
                ?: loadClassOrNull("com.android.systemui.statusbar.phone.CollapsedStatusBarFragment", lpparam.classLoader)
                ?: return

            runCatching {
                mcsbFragmentCls.declaredMethods.filter { it.name == "showSystemIconArea" && it.parameterCount == 1 }.createAfterHooks {
                    for (v in mStatusbarTextIcons) {
                        runCatching { v.callMethod(METHOD_SET_VISIBILITY_BY_CONTROLLER, true) }
                            .onFailure { v.visibility = View.VISIBLE }
                    }
                }
            }

            runCatching {
                mcsbFragmentCls.declaredMethods.filter { it.name == "hideSystemIconArea" && it.parameterCount == 1 }.createAfterHooks {
                    for (v in mStatusbarTextIcons) {
                        runCatching { v.callMethod(METHOD_SET_VISIBILITY_BY_CONTROLLER, false) }
                            .onFailure { v.visibility = View.GONE }
                    }
                }
            }
        }
    }

    private class BatteryWorkerHandler(looper: Looper) : Handler(looper) {
        override fun handleMessage(msg: Message) {
            val isImmediate = msg.what == MSG_WORKER_IMMEDIATE
            if (!isImmediate && msg.what != MSG_WORKER_TICK) return

            removeMessages(MSG_WORKER_TICK)
            if (isImmediate) {
                removeMessages(MSG_WORKER_IMMEDIATE)
            }

            val context = mStatusbarTextIcons.firstOrNull()?.context
            if (context != null) {
                ensureScreenTracking(context)
            }
            if (!StatusBarRefreshClock.isScreenInteractive(context)) {
                pendingSample.set(null)
                return
            }

            val tii = sampleBatteryUpdate()
            val intervalMs = tii.style.intervalMs
            val msUntilBoundary = StatusBarRefreshClock.msUntilNextBoundary(intervalMs)

            if (!isImmediate && mStatusbarTextIcons.isNotEmpty() && msUntilBoundary in 5L..180L) {
                // 预采样完成：交由 StatusBarRefreshClock 在整周期 VSYNC 帧与时钟/网速同帧提交
                pendingSample.set(tii)
            } else {
                pendingSample.set(null)
                mainHandler?.obtainMessage(MSG_DATA_UPDATE, tii)?.sendToTarget()
            }

            sendEmptyMessageDelayed(
                MSG_WORKER_TICK,
                StatusBarRefreshClock.nextPreSampleDelayMs(intervalMs, 60L)
            )
        }

        private fun sampleBatteryUpdate(): TextIconInfo {
            val format = style
            val event = MetricsHelper.readBatteryUeventProps()
            val props = if (liveFormatting) {
                MetricsHelper.completeReadings(event, format) { field ->
                    runCatching {
                        File("/sys/class/power_supply/battery", field).bufferedReader().use { it.readLine()?.trim() }
                    }.getOrNull()
                }
            } else event
            val showBatteryInfo = shouldShowBatteryInfo(props, format.onlyInCharge)
            val batteryInfo = if (showBatteryInfo && props != null) MetricsHelper.buildBatteryInfoText(props, format) else ""

            return TextIconInfo(
                style = format,
                iconShow = showBatteryInfo && batteryInfo.isNotEmpty(),
                iconText = batteryInfo
            )
        }

        private fun shouldShowBatteryInfo(props: Properties?, inCharge: Boolean): Boolean {
            if (!inCharge) {
                return true
            }
            var charging = checkChargeUtilsState()
            if (!charging && props != null) {
                val status = props.getProperty(PROP_POWER_SUPPLY_STATUS)
                charging = "Charging".equals(status, ignoreCase = true)
            }
            return charging
        }

        private fun checkChargeUtilsState(): Boolean {
            val chargeUtilsClass = loadClassOrNull("com.miui.charge.ChargeUtils", lpparam.classLoader)
                ?: loadClassOrNull("com.android.keyguard.charge.ChargeUtils", lpparam.classLoader)
                ?: return false
            val sBatteryStatus = runCatching { chargeUtilsClass.getObjectFieldOrNull(FIELD_S_BATTERY_STATUS) }.getOrNull() ?: return false
            return runCatching { sBatteryStatus.callMethod(METHOD_IS_CHARGING) as Boolean }.getOrDefault(false)
        }
    }

    private object MetricsHelper {
        private val cpuThermalZonePaths: List<String> by lazy {
            findThermalZonePaths(
                listOf("cpu", "soc", "ap", "tsens"),
                listOf("skin", "bcl", "battery", "pa_", "pm", "wifi", "charger", "display")
            )
        }

        private val gpuThermalZonePaths: List<String> by lazy {
            findThermalZonePaths(
                listOf("gpu", "kgsl", "mfg"),
                emptyList()
            )
        }

        private val skinThermalZonePaths: List<String> by lazy {
            findThermalZonePaths(
                listOf("skin", "quiet_therm"),
                emptyList()
            )
        }

        private fun findThermalZonePaths(includeKeywords: List<String>, excludeKeywords: List<String>): List<String> {
            val results = mutableListOf<String>()
            val thermalDir = File("/sys/class/thermal")
            val files = thermalDir.listFiles { file -> file.name.startsWith("thermal_zone") } ?: return results
            for (zoneDir in files) {
                val typeFile = File(zoneDir, "type")
                val tempFile = File(zoneDir, "temp")
                if (typeFile.exists() && tempFile.exists()) {
                    val typeStr = runCatching { typeFile.readText().trim().lowercase(Locale.ROOT) }.getOrNull() ?: continue
                    val matches = includeKeywords.any { typeStr.contains(it) }
                    val excluded = excludeKeywords.any { typeStr.contains(it) }
                    if (matches && !excluded) {
                        results.add(tempFile.absolutePath)
                    }
                }
            }
            return results
        }

        fun readBatteryUeventProps(): Properties? {
            return try {
                FileInputStream(BATTERY_UEVENT_PATH).use { fis ->
                    Properties().apply { load(fis) }
                }
            } catch (_: Throwable) {
                null
            }
        }

        // The power_supply temp attribute is in tenths of a degree even below
        // 10 degrees. Keep the existing magnitude convention for vendor paths.
        private fun normalizeTemperature(raw: Float, battery: Boolean): Float? {
            val magnitude = Math.abs(raw)
            val celsius = when {
                magnitude >= 1000f -> raw / 1000f
                battery || magnitude >= 100f -> raw / 10f
                else -> raw
            }
            return celsius.takeIf { it in -30f..150f }
        }

        private fun readSingleTempFile(path: String): Float? {
            val line = runCatching {
                File(path).bufferedReader().use { it.readLine()?.trim() }
            }.getOrNull() ?: return null
            val raw = line.toFloatOrNull() ?: return null
            return normalizeTemperature(raw, liveFormatting && path == BATTERY_TEMP_PATH)
        }

        private fun readMaxTempFromPaths(paths: List<String>): Float? {
            var maxTemp: Float? = null
            for (path in paths) {
                val temp = readSingleTempFile(path) ?: continue
                if (maxTemp == null || temp > maxTemp) {
                    maxTemp = temp
                }
            }
            return maxTemp
        }

        private fun readBatteryTemperature(props: Properties?): Float {
            val tempVal = props?.getProperty(PROP_POWER_SUPPLY_TEMP)?.toIntOrNull()
            if (tempVal != null && (liveFormatting || tempVal != 0)) {
                return tempVal / 10f
            }
            return readSingleTempFile(BATTERY_TEMP_PATH) ?: 0f
        }

        private fun readShellTemperature(): Float? {
            return readSingleTempFile(BatteryDetailStyle.BOARD_SENSOR_TEMP_PATH)
                ?: readMaxTempFromPaths(skinThermalZonePaths)
        }

        // A few power_supply drivers omit attributes from uevent but expose
        // the corresponding files. Only fill gaps in this worker's private
        // sample; a real zero current (e.g. full charge) must not trigger I/O.
        fun completeReadings(
            event: Properties?,
            format: BatteryDetailStyle,
            read: (String) -> String?
        ): Properties? {
            val data = event ?: Properties()
            if (data.getProperty(PROP_POWER_SUPPLY_CURRENT_NOW)?.toIntOrNull() == null) {
                val current = read("current_now")?.toIntOrNull()
                if (current != null) data.setProperty(PROP_POWER_SUPPLY_CURRENT_NOW, current.toString())
                else if (event == null) return null
            }
            val needsVoltage = format.content == 2 || format.content == 4 || format.content == 5
            if (needsVoltage && data.getProperty(PROP_POWER_SUPPLY_VOLTAGE_NOW)?.toFloatOrNull()?.isFinite() != true) {
                val voltage = read("voltage_now")?.toIntOrNull()
                if (voltage != null && voltage > 0) data.setProperty(PROP_POWER_SUPPLY_VOLTAGE_NOW, voltage.toString())
                else if (event == null) return null
            }
            if (format.onlyInCharge && data.getProperty(PROP_POWER_SUPPLY_STATUS).isNullOrBlank()) {
                read("status")?.let { data.setProperty(PROP_POWER_SUPPLY_STATUS, it) }
            }
            return data
        }

        private fun readCustomTemperature(customTempPath: String): Float? {
            val path = customTempPath.trim()
            if (path.isEmpty()) return null
            return readSingleTempFile(path)
        }

        private fun formatTemperature(tempVal: Float, tempDecimal: Boolean): String {
            return if (tempDecimal) {
                String.format(Locale.getDefault(), "%.1f", tempVal)
            } else {
                val rounded = Math.round(tempVal * 10) / 10f
                if (rounded % 1f == 0f) {
                    rounded.toInt().toString()
                } else {
                    String.format(Locale.getDefault(), "%.1f", rounded)
                }
            }
        }

        private fun computeTemperature(props: Properties, format: BatteryDetailStyle): String {
            val tempC = when (format.tempSource) {
                1 -> readMaxTempFromPaths(cpuThermalZonePaths)
                2 -> readMaxTempFromPaths(gpuThermalZonePaths)
                3 -> readShellTemperature()
                4 -> readCustomTemperature(format.customTempPath)
                else -> null
            } ?: readBatteryTemperature(props)

            return formatTemperature(tempC, format.tempDecimal)
        }

        private fun formatCurrent(raw: Int, positive: Boolean, hideUnit: Boolean): String {
            val current = if (positive) Math.abs(raw) else raw
            val amps = Math.abs(raw) > 999
            val value = if (amps) {
                String.format(Locale.getDefault(), "%.2f", current / 1000f)
            } else {
                current.toString()
            }
            if (hideUnit) return value
            return value + if (amps) UNIT_A else UNIT_MA
        }

        private fun computeWattage(props: Properties, signedRawCurr: Int, wattPositive: Boolean): String {
            val voltProp = props.getProperty(PROP_POWER_SUPPLY_VOLTAGE_NOW)
            val voltVal = (voltProp?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f) / 1000000f
            var watt = (voltVal * signedRawCurr) / 1000f
            if (wattPositive) {
                watt = Math.abs(watt)
            }
            if (Math.abs(watt) < 0.005f) {
                watt = 0f
            }
            return String.format(Locale.getDefault(), "%.2f", watt)
        }

        fun buildBatteryInfoText(props: Properties, format: BatteryDetailStyle): String {
            // A current-only or power-only label must not poll thermal zones
            // or an unused custom file. Both electrical values use one sample.
            val rawCurr = format.currentMilliAmps(props.getProperty(PROP_POWER_SUPPLY_CURRENT_NOW)?.toIntOrNull() ?: 0)
            val hideElectrical = format.hideUnit == 1 || format.hideUnit == 3
            // The positive-current switch only affects the current label. Power always uses the signed sample.
            fun current() = formatCurrent(rawCurr, format.positive, hideElectrical)
            fun power() = computeWattage(props, rawCurr, format.wattPositive) + if (hideElectrical) "" else UNIT_WATT
            fun temperature() = computeTemperature(props, format) +
                if (format.hideUnit == 1 || format.hideUnit == 2) "" else UNIT_CELSIUS
            fun pair(a: String, b: String): String {
                val separator = if (format.singleRow) " " else "\n"
                return if (format.reverseOrder) b + separator + a else a + separator + b
            }
            return when (format.content) {
                1 -> pair(temperature(), current())
                2 -> power()
                4 -> pair(temperature(), power())
                5 -> pair(current(), power())
                else -> current()
            }
        }
    }

    private object ViewHelper {
        fun isCustomTextIcon(view: View): Boolean {
            return view.getTag(textIconTagId) == ICON_TYPE || TAG_SLOT_TEXT_ICON == view.tag
        }

        fun createStatusbarTextIcon(
            nsvCls: Class<*>,
            mContext: Context,
            lp: ViewGroup.LayoutParams,
            fromController: Boolean
        ): View {
            val constructors = Constructors.find(nsvCls).toList()
            val constructor = constructors.firstOrNull { it.parameterCount == 1 && it.parameterTypes[0] == Context::class.java }
                ?: constructors.firstOrNull { it.parameterCount == 2 }
                ?: constructors.first()

            val iconView = try {
                isCreatingCustomIcon = true
                if (constructor.parameterCount == 1) {
                    constructor.newInstance(mContext) as ViewGroup
                } else {
                    constructor.newInstance(mContext, null) as ViewGroup
                }
            } finally {
                isCreatingCustomIcon = false
            }

            (iconView as? LinearLayout)?.orientation = LinearLayout.VERTICAL
            iconView.tag = TAG_SLOT_TEXT_ICON
            iconView.setTag(textIconTagId, ICON_TYPE)
            iconView.layoutParams = lp

            val container = FrameLayout(mContext).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }

            val number = TextView(mContext).apply {
                tag = TAG_NETWORK_SPEED_NUMBER
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
                gravity = Gravity.CENTER
                isSingleLine = false
            }
            container.addView(number)

            val unit = TextView(mContext).apply {
                tag = TAG_NETWORK_SPEED_UNIT
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 0)
                visibility = View.GONE
                isSingleLine = true
            }
            container.addView(unit)
            iconView.addView(container)

            runCatching { iconView.setObjectField(FIELD_CONTAINER, container) }
            runCatching { iconView.setObjectField(FIELD_NETWORK_SPEED_NUMBER_TEXT, number) }
            runCatching { iconView.setObjectField(FIELD_NETWORK_SPEED_UNIT_TEXT, unit) }
            val visApplied = runCatching {
                val setVis = nsvSetVisByControllerMethod
                if (setVis != null) {
                    setVis.invoke(iconView, true)
                } else {
                    iconView.callMethod(METHOD_SET_VISIBILITY_BY_CONTROLLER, true)
                }
                true
            }.getOrDefault(false)
            if (!visApplied) {
                runCatching { iconView.setObjectField(FIELD_VISIBLE_BY_CONTROLLER, true) }
                iconView.visibility = View.VISIBLE
            }
            runCatching {
                iconView.javaClass.declaredMethods.filter { it.name.startsWith("updateResources") }.forEach {
                    it.isAccessible = true
                    it.invoke(iconView)
                }
            }

            initStatusbarTextIcon(mContext, lp, iconView, fromController)
            return iconView
        }

        private fun isMultiLineContent(contentMode: Int): Boolean {
            return contentMode == 1 || contentMode == 4 || contentMode == 5
        }

        private fun buildVariationTypeface(fontPath: String, weight: Int): Typeface? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
            if (!File(fontPath).exists()) return null
            return runCatching {
                Typeface.Builder(fontPath)
                    .setFontVariationSettings("'wght' $weight")
                    .build()
            }.getOrNull()
        }

        private fun applyClockTypeface(iconTextView: TextView, isBold: Boolean) {
            val miuiConfigsCls = loadClassOrNull(CLASS_MIUI_CONFIGS, lpparam.classLoader)
            if (miuiConfigsCls != null) {
                val isPad = runCatching { miuiConfigsCls.getField("IS_PAD").getBoolean(null) }.getOrDefault(false)
                val fontPath = runCatching { miuiConfigsCls.getField("FONT_MIPRO_PATH").get(null) as? String }.getOrNull()
                    ?.takeIf { it.isNotEmpty() }
                    ?: PropUtils.getProp(PROP_MI_FONT_PATH, DEFAULT_MISANS_FONT_PATH)
                val targetTf = if (isBold) {
                    buildVariationTypeface(fontPath, 650)
                        ?: runCatching { miuiConfigsCls.getField("sMiproTypefaceWght600").get(null) as? Typeface }.getOrNull()
                } else {
                    if (isPad) {
                        runCatching { miuiConfigsCls.getMethod("getMiProTypefaceWght460").invoke(null) as? Typeface }.getOrNull()
                    } else {
                        null
                    } ?: runCatching { miuiConfigsCls.getField("sMiproTypefaceWght500").get(null) as? Typeface }.getOrNull()
                        ?: buildVariationTypeface(fontPath, 500)
                }
                if (targetTf != null) {
                    val applied = runCatching {
                        val method = miuiConfigsCls.getDeclaredMethod(
                            "applyStatusBarTypeface",
                            Typeface::class.java,
                            Array<TextView>::class.java
                        )
                        method.isAccessible = true
                        method.invoke(null, targetTf, arrayOf(iconTextView))
                        true
                    }.getOrDefault(false)
                    if (applied) return
                    iconTextView.typeface = targetTf
                    return
                }
            }

            val fontPath = PropUtils.getProp(PROP_MI_FONT_PATH, DEFAULT_MISANS_FONT_PATH)
            val variationTf = buildVariationTypeface(fontPath, if (isBold) 650 else 500)
            if (variationTf != null) {
                iconTextView.typeface = variationTf
                return
            }

            val familyName = if (isBold) FONT_MIPRO_BOLD else FONT_MIPRO_MEDIUM
            iconTextView.typeface = runCatching {
                Typeface.create(familyName, if (isBold) Typeface.BOLD else Typeface.NORMAL)
            }.getOrNull()
                ?: runCatching {
                    Typeface.create(FONT_MISANS, if (isBold) Typeface.BOLD else Typeface.NORMAL)
                }.getOrNull()
                ?: if (isBold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }

        @SuppressLint("DiscouragedApi")
        fun initStatusbarTextIcon(
            mContext: Context,
            lp: ViewGroup.LayoutParams,
            iconView: View,
            fromController: Boolean
        ) {
            if (!fromController) {
                runCatching { iconView.callMethod(METHOD_SET_BLOCKED, false) }
            }
            val iconTextView = iconView.getObjectFieldOrNullAs<TextView>(FIELD_NETWORK_SPEED_NUMBER_TEXT)
                ?: (iconView as? TextView) ?: return
            clearBlurEffect(iconView, iconTextView)

            val format = style
            val hasPair = isMultiLineContent(format.content)
            val isMultiLine = hasPair && !format.singleRow
            // Keep the small default when joining two readings. The OS4 right
            // icon container can hide a clock-sized pair for lack of space.
            val compactPair = liveFormatting && fromController && hasPair && !format.fontSizeEnable
            val res = mContext.resources
            val styleId = if (isMultiLine || compactPair) {
                res.getIdentifier(STYLE_NETWORK_SPEED_NUMBER, "style", PKG_SYSTEMUI)
                    .takeIf { it != 0 }
                    ?: res.getIdentifier(STYLE_CLOCK, "style", PKG_SYSTEMUI)
            } else {
                res.getIdentifier(STYLE_CLOCK, "style", PKG_SYSTEMUI)
                    .takeIf { it != 0 }
                    ?: res.getIdentifier(STYLE_NETWORK_SPEED_NUMBER, "style", PKG_SYSTEMUI)
            }
            if (styleId != 0) {
                iconTextView.setTextAppearance(styleId)
            }
            if (!isBatteryAtRight || !reapplyNetworkSpeedTint(iconView)) {
                syncColorWithClock(iconView)
            }

            applyClockTypeface(iconTextView, format.bold)
            iconTextView.includeFontPadding = false

            if (isMultiLine) {
                iconTextView.isSingleLine = false
                iconTextView.maxLines = 2
                iconTextView.setLineSpacing(0f, format.lineSpacing * 0.05f)
            } else {
                iconTextView.isSingleLine = true
            }

            if (format.fontSizeEnable) {
                // OS4 uses the same half-dp slider for every content and row mode.
                val setSize = if (liveFormatting || isMultiLine) format.fontSize * 0.5f else format.fontSize.toFloat()
                iconTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, setSize)
            }

            val leftMarginPx = dp2px(format.leftMargin * 0.5f)
            val rightMarginPx = dp2px(format.rightMargin * 0.5f)
            val topMarginPx = if (format.verticalOffset != 40) {
                dp2px((format.verticalOffset - 40) * 0.1f)
            } else {
                0
            }
            iconTextView.setPaddingRelative(leftMarginPx, topMarginPx, rightMarginPx, 0)
            iconTextView.translationX = 0f
            iconTextView.translationY = 0f

            val hasFixedWidth = format.fixedWidth > 10
            lp.width = if (hasFixedWidth) {
                (mContext.resources.displayMetrics.density * format.fixedWidth).toInt()
            } else {
                ViewGroup.LayoutParams.WRAP_CONTENT
            }
            // On OS4 the controller may fix the height to one icon even when
            // it accepts WRAP_CONTENT for the width. Let the parent measure
            // this custom label (including line spacing and top padding).
            if (liveFormatting && fromController && lp.height > 0) {
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
            }
            iconView.layoutParams = lp

            val childWidth = if (hasFixedWidth) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
            val container = iconView.getObjectFieldOrNullAs<View>(FIELD_CONTAINER)
            if (container != null && container !== iconTextView) {
                container.layoutParams?.let { clp ->
                    if (clp.width != childWidth) {
                        clp.width = childWidth
                        container.layoutParams = clp
                    }
                }
            }
            iconTextView.layoutParams?.let { tlp ->
                if (tlp.width != childWidth) {
                    tlp.width = childWidth
                    iconTextView.layoutParams = tlp
                }
            }

            iconTextView.gravity = when (format.align) {
                2 -> Gravity.START or Gravity.CENTER_VERTICAL
                4 -> Gravity.END or Gravity.CENTER_VERTICAL
                else -> Gravity.CENTER
            }
        }
    }
}
