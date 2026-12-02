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
import android.content.SharedPreferences
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Message
import android.os.PowerManager
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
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
import java.util.Collections
import java.util.Locale
import java.util.Properties
import java.util.WeakHashMap
import java.util.concurrent.CopyOnWriteArrayList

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
    private const val BOARD_SENSOR_TEMP_PATH = "/sys/class/thermal/thermal_message/board_sensor_temp"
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

    private val isBatteryAtRight by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_battery_detail_at_right")
    }
    private val content by lazy {
        PrefsBridge.getStringAsInt("system_ui_statusbar_battery_detail_content", 1)
    }
    private val hideUnit by lazy {
        PrefsBridge.getStringAsInt("system_ui_statusbar_battery_detail_hide_unit", 0)
    }
    @Volatile
    private var tempSource: Int = 0
    @Volatile
    private var customTempPath: String = ""
    private val tempDecimal by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_battery_detail_temp_decimal")
    }
    private val positive by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_battery_detail_positive")
    }
    private val fixCurrentRatio by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_battery_detail_fix_current_ratio")
    }
    private val singleRow by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_battery_detail_single_row")
    }
    private val reverseOrder by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_battery_detail_reverse_order")
    }
    private val inCharge by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_battery_detail_in_charge")
    }
    private val updateSpacing by lazy {
        PrefsBridge.getInt("system_ui_statusbar_battery_detail_update_spacing", 2).coerceIn(1, 10)
    }
    private val fontSize by lazy {
        PrefsBridge.getInt("system_ui_statusbar_battery_detail_font_size", 14)
    }
    private val bold by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_battery_detail_bold")
    }
    private val align by lazy {
        PrefsBridge.getStringAsInt("system_ui_statusbar_battery_detail_align", 1)
    }
    private val fixedWidth by lazy {
        PrefsBridge.getInt("system_ui_statusbar_battery_detail_fixed_width", 10)
    }
    private val leftMargin by lazy {
        PrefsBridge.getInt("system_ui_statusbar_battery_detail_left_margin", 4)
    }
    private val rightMargin by lazy {
        PrefsBridge.getInt("system_ui_statusbar_battery_detail_right_margin", 4)
    }
    private val verticalOffset by lazy {
        PrefsBridge.getInt("system_ui_statusbar_battery_detail_vertical_offset", 8)
    }

    private val textIconTagId = getFakeResId("battery_text_icon_tag")
    private val pendingClearBlurTagId = getFakeResId("battery_pending_clear_blur_tag")
    private val mStatusbarTextIcons = CopyOnWriteArrayList<View>()
    private val clockCache = Collections.synchronizedMap(WeakHashMap<View, WeakReference<TextView>>())
    @Volatile private var cachedClockId = -1

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var mainHandler: Handler? = null

    private data class TextIconInfo(
        var iconShow: Boolean = true,
        var iconText: String = ""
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

        startDataCollection()
        setupHotReloadCleanup()
    }

    private val prefChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key?.removePrefix("prefs_key_")) {
            KEY_TEMP_SOURCE -> {
                tempSource = PrefsBridge.getStringAsInt(KEY_TEMP_SOURCE, 0)
                workerHandler?.sendEmptyMessage(MSG_WORKER_TICK)
            }
            KEY_CUSTOM_TEMP_PATH -> {
                customTempPath = PrefsBridge.getString(KEY_CUSTOM_TEMP_PATH, "")
                workerHandler?.sendEmptyMessage(MSG_WORKER_TICK)
            }
        }
    }

    private fun setupHotReloadCleanup() {
        registerHotReloadCleanup {
            runCatching {
                PrefsBridge.getSharedPreferences()?.unregisterOnSharedPreferenceChangeListener(prefChangeListener)
            }
            workerHandler?.removeCallbacksAndMessages(null)
            workerThread?.quitSafely()
            workerThread = null
            workerHandler = null
            mainHandler?.removeCallbacksAndMessages(null)
            mainHandler = null
            mStatusbarTextIcons.clear()
            clockCache.clear()
            cachedClockId = -1
        }
    }

    private fun setupNetworkSpeedViewHooks(nsvCls: Class<*>) {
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
                    val number = nsView.getObjectFieldOrNullAs<TextView>(FIELD_NETWORK_SPEED_NUMBER_TEXT) ?: (nsView as? TextView)
                    if (visible && number != null && number.visibility != View.VISIBLE) {
                        number.visibility = View.VISIBLE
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
            nsvCls.declaredMethods.filter { it.name == "setBlurRadius" && it.parameterCount == 1 }.createAfterHooks { param ->
                val nsView = param.thisObject as? View
                if (nsView != null && ViewHelper.isCustomTextIcon(nsView)) {
                    val radius = param.args[0] as? Int ?: 0
                    if (radius == 0 && (nsView.width == 0 || nsView.height == 0)) {
                        nsView.setTag(pendingClearBlurTagId, true)
                    } else if (radius == 0) {
                        nsView.setTag(pendingClearBlurTagId, null)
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
        val number = iconView.getObjectFieldOrNullAs<TextView>(FIELD_NETWORK_SPEED_NUMBER_TEXT)
            ?: (iconView as? TextView)
        if (number != null && clock != null) {
            val colors = clock.textColors
            if (colors != null) {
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
        tempSource = PrefsBridge.getStringAsInt(KEY_TEMP_SOURCE, 0)
        customTempPath = PrefsBridge.getString(KEY_CUSTOM_TEMP_PATH, "")
        runCatching {
            PrefsBridge.getSharedPreferences()?.registerOnSharedPreferenceChangeListener(prefChangeListener)
        }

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
        handler.sendEmptyMessage(MSG_WORKER_TICK)
    }

    private fun clearBlurEffect(iconView: View, numberView: View?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                if (iconView.callMethod("getRenderEffect") != null) {
                    iconView.setRenderEffect(null)
                }
            }
            if (numberView != null) {
                runCatching {
                    if (numberView.callMethod("getRenderEffect") != null) {
                        numberView.setRenderEffect(null)
                    }
                }
            }
        }
        if (iconView.width > 0 && iconView.height > 0) {
            val helper = iconView.getObjectFieldOrNull("mHelper")
            val currentRadius = runCatching { iconView.callMethod("getBlurRadius") as? Int }.getOrNull()
                ?: runCatching { helper?.getIntField("blurRadius") }.getOrNull()
                ?: 0
            val pendingClear = iconView.getTag(pendingClearBlurTagId) == true
            if (currentRadius != 0 || pendingClear) {
                if (currentRadius == 0 && helper != null) {
                    runCatching { helper.setObjectField("blurRadius", -1) }
                }
                runCatching { iconView.callMethod("setBlurRadius", 0) }
                iconView.setTag(pendingClearBlurTagId, null)
            }
        }
    }

    private fun updateStatusbarViews(tii: TextIconInfo) {
        for (tv in mStatusbarTextIcons) {
            runCatching { tv.callMethod(METHOD_SET_VISIBILITY_BY_CONTROLLER, tii.iconShow) }
                .onFailure { tv.visibility = if (tii.iconShow) View.VISIBLE else View.GONE }
            if (tii.iconShow) {
                val number = tv.getObjectFieldOrNullAs<TextView>(FIELD_NETWORK_SPEED_NUMBER_TEXT)
                    ?: (tv as? TextView)
                runCatching { tv.callMethod(METHOD_SET_NETWORK_SPEED, tii.iconText, "") }
                    .onFailure {
                        number?.text = tii.iconText
                    }
                if (!isBatteryAtRight) {
                    syncColorWithClock(tv)
                }
                if (tv.visibility == View.VISIBLE && tv.alpha >= 0.99f) {
                    clearBlurEffect(tv, number)
                }
            }
        }
    }

    private object RightSideHookHelper {
        fun setup(nsvCls: Class<*>) {
            setupStatusBarIconList()
            setupNetworkSpeedController()
            setupStatusBarIconControllerImpl()
            setupIconManager(nsvCls)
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
                                val netSpeedIndex = slotList.indexOf(SLOT_NETWORK_SPEED)
                                if (netSpeedIndex >= 0) {
                                    slotList.add(netSpeedIndex + 1, SLOT_NAME)
                                } else {
                                    slotList.add(SLOT_NAME)
                                }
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
        }

        private fun setupIconManager(nsvCls: Class<*>) {
            val iconManagerCls = loadClassOrNull("com.android.systemui.statusbar.phone.ui.IconManager", lpparam.classLoader)
                ?: loadClassOrNull("com.android.systemui.statusbar.phone.StatusBarIconController\$IconManager", lpparam.classLoader)
                ?: return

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
            val lp = runCatching { param.thisObject.callMethod(METHOD_ON_CREATE_LAYOUT_PARAMS) as LinearLayout.LayoutParams }
                .getOrElse { LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT) }
            val mGroup = param.thisObject.getObjectField(FIELD_M_GROUP) as ViewGroup
            val existing = mGroup.findViewWithTag<View>(TAG_SLOT_TEXT_ICON)
            if (existing != null) {
                if (!mStatusbarTextIcons.contains(existing)) {
                    mStatusbarTextIcons.add(existing)
                }
                param.result = existing
            } else {
                val iconView = ViewHelper.createStatusbarTextIcon(nsvCls, mContext, lp, true)
                val index = (param.args[0] as? Int ?: 0).coerceAtLeast(0).coerceAtMost(mGroup.childCount)
                mGroup.addView(iconView, index)
                mStatusbarTextIcons.add(iconView)
                param.result = iconView
            }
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
                if (!mStatusbarTextIcons.contains(existing)) {
                    mStatusbarTextIcons.add(existing)
                }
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
            mStatusbarTextIcons.add(iconView)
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
            if (msg.what == MSG_WORKER_TICK) {
                processBatteryUpdate()
                removeMessages(MSG_WORKER_TICK)
                sendEmptyMessageDelayed(MSG_WORKER_TICK, updateSpacing * 1000L)
            }
        }

        private fun processBatteryUpdate() {
            val context = mStatusbarTextIcons.firstOrNull()?.context
            val powerMgr = context?.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val isScreenOn = powerMgr?.isInteractive ?: true
            if (!isScreenOn) {
                return
            }

            val props = MetricsHelper.readBatteryUeventProps()
            val showBatteryInfo = shouldShowBatteryInfo(props)
            val batteryInfo = if (showBatteryInfo && props != null) MetricsHelper.buildBatteryInfoText(props) else ""

            val tii = TextIconInfo(
                iconShow = showBatteryInfo && batteryInfo.isNotEmpty(),
                iconText = batteryInfo
            )
            mainHandler?.obtainMessage(MSG_DATA_UPDATE, tii)?.sendToTarget()
        }

        private fun shouldShowBatteryInfo(props: Properties?): Boolean {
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

        private fun readSingleTempFile(path: String): Float? {
            val line = runCatching {
                File(path).bufferedReader().use { it.readLine()?.trim() }
            }.getOrNull() ?: return null
            val rawVal = line.toFloatOrNull() ?: return null
            val absVal = Math.abs(rawVal)
            val tempC = when {
                absVal >= 1000f -> rawVal / 1000f
                absVal >= 100f -> rawVal / 10f
                else -> rawVal
            }
            return if (tempC in -30f..150f) tempC else null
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
            val tempProp = props?.getProperty(PROP_POWER_SUPPLY_TEMP)
            val tempVal = if (!TextUtils.isEmpty(tempProp)) tempProp?.toIntOrNull() ?: 0 else 0
            if (tempVal != 0) {
                return tempVal / 10f
            }
            return readSingleTempFile(BATTERY_TEMP_PATH) ?: 0f
        }

        private fun readShellTemperature(): Float? {
            return readSingleTempFile(BOARD_SENSOR_TEMP_PATH)
                ?: readMaxTempFromPaths(skinThermalZonePaths)
        }

        private fun readCustomTemperature(): Float? {
            val path = customTempPath.trim()
            if (path.isEmpty()) return null
            return readSingleTempFile(path)
        }

        private fun formatTemperature(tempVal: Float): String {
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

        private fun computeTemperature(props: Properties): String {
            val tempC = when (tempSource) {
                1 -> readMaxTempFromPaths(cpuThermalZonePaths)
                2 -> readMaxTempFromPaths(gpuThermalZonePaths)
                3 -> readShellTemperature()
                4 -> readCustomTemperature()
                else -> null
            } ?: readBatteryTemperature(props)

            return formatTemperature(tempC)
        }

        private fun computeCurrent(props: Properties): Pair<String, Int> {
            val currentRatio = if (fixCurrentRatio) 1f else 1000f
            val curProp = props.getProperty(PROP_POWER_SUPPLY_CURRENT_NOW)
            val curReadVal = if (!TextUtils.isEmpty(curProp)) curProp.toIntOrNull() ?: 0 else 0
            var rawCurr = -1 * Math.round(curReadVal / currentRatio)
            if (positive) {
                rawCurr = Math.abs(rawCurr)
            }
            val currVal = if (Math.abs(rawCurr) > 999) {
                String.format(Locale.getDefault(), "%.2f", rawCurr / 1000f)
            } else {
                rawCurr.toString()
            }
            return Pair(currVal, rawCurr)
        }

        private fun computeWattage(props: Properties, rawCurr: Int): String {
            val voltProp = props.getProperty(PROP_POWER_SUPPLY_VOLTAGE_NOW)
            val voltVal = if (!TextUtils.isEmpty(voltProp)) (voltProp.toFloatOrNull() ?: 0f) / 1000000f else 0f
            return String.format(Locale.getDefault(), "%.2f", Math.abs(voltVal * rawCurr) / 1000f)
        }

        fun buildBatteryInfoText(props: Properties): String {
            val tempStr = computeTemperature(props) + if (hideUnit == 1 || hideUnit == 2) "" else UNIT_CELSIUS
            val (currValue, rawCurr) = computeCurrent(props)
            val preferred = if (Math.abs(rawCurr) > 999) UNIT_A else UNIT_MA
            val currStr = currValue + if (hideUnit == 1 || hideUnit == 3) "" else preferred
            val wattStr = computeWattage(props, rawCurr) + if (hideUnit == 1 || hideUnit == 3) "" else UNIT_WATT
            val splitChar = if (singleRow) " " else "\n"

            return when (content) {
                1 -> if (reverseOrder) currStr + splitChar + tempStr else tempStr + splitChar + currStr
                2 -> wattStr
                3 -> currStr
                4 -> if (reverseOrder) wattStr + splitChar + tempStr else tempStr + splitChar + wattStr
                5 -> if (reverseOrder) wattStr + splitChar + currStr else currStr + splitChar + wattStr
                else -> currStr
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

            val iconView = if (constructor.parameterCount == 1) {
                constructor.newInstance(mContext) as ViewGroup
            } else {
                constructor.newInstance(mContext, null) as ViewGroup
            }

            iconView.tag = TAG_SLOT_TEXT_ICON
            iconView.setTag(textIconTagId, ICON_TYPE)
            iconView.layoutParams = lp

            val number = TextView(mContext).apply {
                tag = TAG_NETWORK_SPEED_NUMBER
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                isSingleLine = false
            }
            iconView.addView(number)

            val unit = TextView(mContext).apply {
                tag = TAG_NETWORK_SPEED_UNIT
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 0)
                visibility = View.GONE
                isSingleLine = true
            }
            iconView.addView(unit)

            runCatching { iconView.setObjectField(FIELD_CONTAINER, number) }
            runCatching { iconView.setObjectField(FIELD_NETWORK_SPEED_NUMBER_TEXT, number) }
            runCatching { iconView.setObjectField(FIELD_NETWORK_SPEED_UNIT_TEXT, unit) }
            runCatching { iconView.setObjectField(FIELD_VISIBLE_BY_CONTROLLER, true) }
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

            val res = mContext.resources
            val styleId = res.getIdentifier(STYLE_CLOCK, "style", PKG_SYSTEMUI)
                .takeIf { it != 0 }
                ?: res.getIdentifier(STYLE_NETWORK_SPEED_NUMBER, "style", PKG_SYSTEMUI)
            if (styleId != 0) {
                iconTextView.setTextAppearance(styleId)
            }
            if (!isBatteryAtRight || !reapplyNetworkSpeedTint(iconView)) {
                syncColorWithClock(iconView)
            }

            applyClockTypeface(iconTextView, bold)
            iconTextView.includeFontPadding = false

            val fSize = fontSize * 0.5f
            if (isMultiLineContent(content) && !singleRow) {
                iconTextView.isSingleLine = false
                iconTextView.maxLines = 2
                val lineSpacing = if (fSize > 8.5f) 0.85f else 0.8f
                iconTextView.setLineSpacing(0f, lineSpacing)
            } else {
                iconTextView.isSingleLine = true
            }

            iconTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, fSize)

            val leftMarginPx = dp2px(leftMargin * 0.5f)
            val rightMarginPx = dp2px(rightMargin * 0.5f)
            iconTextView.setPaddingRelative(leftMarginPx, 0, rightMarginPx, 0)
            iconTextView.translationX = 0f
            iconTextView.translationY = if (verticalOffset != 8) dp2px((verticalOffset - 8) * 0.5f).toFloat() else 0f

            if (fixedWidth > 10) {
                lp.width = dp2px(fixedWidth.toFloat())
                iconView.layoutParams = lp
            }

            iconTextView.gravity = when (align) {
                2 -> Gravity.START or Gravity.CENTER_VERTICAL
                4 -> Gravity.END or Gravity.CENTER_VERTICAL
                else -> Gravity.CENTER
            }
        }
    }
}
