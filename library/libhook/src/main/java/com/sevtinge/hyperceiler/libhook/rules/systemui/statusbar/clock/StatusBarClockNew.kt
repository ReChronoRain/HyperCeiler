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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.StatusBarRefreshClock
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.support.ClockFormatSession
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.support.ClockIslandAvoidanceController
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.Miui.isPad
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isHyperOSVersion
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px
import com.sevtinge.hyperceiler.libhook.utils.hookapi.LazyClass.mNewClockClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.beforeHookMethod
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.core.java.Constructors
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHooks
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.Locale
import java.util.TimeZone
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

object StatusBarClockNew : BaseHook() {
    private const val STATE_CLOCK_VIEWS = "StatusBarClockNew.clockViews"
    private val statusBarClass by lazy {
        loadClass("com.android.systemui.statusbar.views.MiuiClock")
    }

    private val ssRegex by lazy { Regex("(ss|s)") }

    private val secondsFrameCallback = SecondsFrameCallback()
    private val headerSize = HeaderClockSizeOS4 { controller ->
        val context = controller.javaClass.getField("context").get(controller) as Context
        context.resources.displayMetrics.density
    }

    private val useHeaderWeight by lazy { isHyperOSVersion(4f) && !isPad() }
    private val weightedHeaders = Collections.newSetFromMap(WeakHashMap<TextView, Boolean>())

    // 仅标记模块实际添加的字重。系统已有的加粗、字体、字号及其他绘制标志都保留。
    private fun setHeaderWeight(text: TextView, enabled: Boolean) {
        val flags = text.paintFlags
        val bold = Paint.FAKE_BOLD_TEXT_FLAG
        if (enabled) {
            if (flags and bold == 0) {
                weightedHeaders.add(text)
                text.paintFlags = flags or bold
            }
        } else if (weightedHeaders.remove(text) && flags and bold != 0) {
            text.paintFlags = flags and bold.inv()
        }
    }

    private fun clearHeaderWeight() {
        weightedHeaders.toList().forEach { setHeaderWeight(it, false) }
    }

    private val updateTimeMethodCache = ConcurrentHashMap<Class<*>, Method>()
    private val clockEntryNameCache = ConcurrentHashMap<Int, String>()

    private fun getClockEntryName(textView: TextView): String? {
        val id = textView.id
        if (id == View.NO_ID) return null
        clockEntryNameCache[id]?.let { return it }
        val resolved = runCatching { textView.resources.getResourceEntryName(id) }.getOrNull() ?: return null
        clockEntryNameCache[id] = resolved
        return resolved
    }

    private val formatExecutorHolder = lazy { Executors.newSingleThreadExecutor() }

    private val formatExecutor: ExecutorService
        get() = formatExecutorHolder.value

    private val mainFormatPatternSb = StringBuilder(64)
    private val mainFormatOutSb = StringBuilder(128)
    private data class MinuteSecondTemplate(
        val minuteKey: Long,
        val localeHash: Int,
        val is24Hour: Boolean,
        val template: String,
        val secPos: Int
    )

    private const val SEC_SENTINEL = '\uE001'
    private var lastMainFormatSec = Long.MIN_VALUE
    private val mainFormatCache = HashMap<String, String>(4)
    private val minuteTemplateCache = HashMap<String, MinuteSecondTemplate>(4)

    private data class CachedClockData(
        val controllerRef: WeakReference<Any>,
        val calendarRef: WeakReference<Any>,
        val calendarClass: Class<*>?,
        val setTimeMethod: Method?,
        val formatMethod: Method?
    )

    private val clockDataCache: MutableMap<TextView, CachedClockData> =
        Collections.synchronizedMap(WeakHashMap())

    private val allClockViews: MutableSet<TextView> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    @Volatile private var sBold: Boolean = false
    @Volatile private var bBold: Boolean = false
    @Volatile private var nBold: Boolean = false
    @Volatile private var pBold: Boolean = false
    @Volatile private var isSync: Boolean = false
    @Volatile private var isHidePClock: Boolean = false
    @Volatile private var clockSizeS: Int = 12
    @Volatile private var clockSizeB: Int = 50
    @Volatile private var clockSizeN: Int = 12
    @Volatile private var clockSizeP: Int = 12
    @Volatile private var clockTextSpacing: Int = 16
    @Volatile private var sClockLeftMargin: Int = 0
    @Volatile private var sClockRightMargin: Int = 0
    @Volatile private var sClockVerticalOffset: Int = 12
    @Volatile private var fixedWidth: Int = 30
    @Volatile private var bClockLeftMargin: Int = 0
    @Volatile private var bClockRightMargin: Int = 0
    @Volatile private var bClockVerticalOffset: Int = 12
    @Volatile private var nClockLeftMargin: Int = 0
    @Volatile private var nClockRightMargin: Int = 0
    @Volatile private var nClockVerticalOffset: Int = 12
    @Volatile private var pClockLeftMargin: Int = 0
    @Volatile private var pClockRightMargin: Int = 0
    @Volatile private var pClockVerticalOffset: Int = 12
    @Volatile private var clockAlign: Int = 0
    private val clockLineAlignment = ClockLineAlignment()

    // 时钟格式
    @Volatile private var getFormatS: String = "HH:mm"
    @Volatile private var getFormatB: String = "HH:mm"
    @Volatile private var getFormatN: String = ""
    @Volatile private var getFormatP: String = ""
    @Volatile private var getClockStyle: Int = 0

    @Volatile private var safeFormatS: String = "HH:mm"
    @Volatile private var safeFormatB: String = "HH:mm"
    @Volatile private var safeFormatN: String = ""
    @Volatile private var safeFormatP: String = ""
    @Volatile private var sClockName: String = "HH:mm"

    @Volatile private var lastCcExpansionProgress: Float = 0f
    @Volatile private var avoidIsland: Boolean = false

    private val avoidanceController = ClockIslandAvoidanceController(
        isConfigured = { isMoreHyperOSVersion(3f) && avoidIsland && fixedWidth <= 30 },
        baseFormatProvider = { sClockName }
    )

    private fun reloadPrefs() {
        avoidIsland = PrefsBridge.getBoolean("system_ui_statusbar_clock_avoid_island", false)
        sBold = PrefsBridge.getBoolean("system_ui_statusbar_clock_bold")
        bBold = PrefsBridge.getBoolean("system_ui_statusbar_clock_big_bold")
        nBold = PrefsBridge.getBoolean("system_ui_statusbar_clock_small_bold")
        pBold = PrefsBridge.getBoolean("system_ui_statusbar_clock_pad_bold")
        isSync = PrefsBridge.getBoolean("system_ui_disable_clock_synch")
        isHidePClock = PrefsBridge.getBoolean("system_ui_statusbar_clock_pad_hide")
        clockSizeS = PrefsBridge.getInt("system_ui_statusbar_clock_size_1", 12)
        clockSizeB = PrefsBridge.getInt("system_ui_statusbar_clock_size_2", 50)
        clockSizeN = PrefsBridge.getInt("system_ui_statusbar_clock_size_3", 12)
        clockSizeP = PrefsBridge.getInt("system_ui_statusbar_clock_size_4", 12)
        clockTextSpacing = PrefsBridge.getInt("system_ui_statusbar_clock_double_spacing_margin_1", 16)
        sClockLeftMargin = PrefsBridge.getInt("system_ui_statusbar_clock_left_margin_1", 0)
        sClockRightMargin = PrefsBridge.getInt("system_ui_statusbar_clock_right_margin_1", 0)
        sClockVerticalOffset = PrefsBridge.getInt("system_ui_statusbar_clock_vertical_offset_1", 12)
        fixedWidth = PrefsBridge.getInt("system_ui_statusbar_clock_fixedcontent_width_1", 30)
        bClockLeftMargin = PrefsBridge.getInt("system_ui_statusbar_clock_left_margin_2", 0)
        bClockRightMargin = PrefsBridge.getInt("system_ui_statusbar_clock_right_margin_2", 0)
        bClockVerticalOffset = PrefsBridge.getInt("system_ui_statusbar_clock_vertical_offset_2", 12)
        nClockLeftMargin = PrefsBridge.getInt("system_ui_statusbar_clock_left_margin_3", 0)
        nClockRightMargin = PrefsBridge.getInt("system_ui_statusbar_clock_right_margin_3", 0)
        nClockVerticalOffset = PrefsBridge.getInt("system_ui_statusbar_clock_vertical_offset_3", 12)
        pClockLeftMargin = PrefsBridge.getInt("system_ui_statusbar_clock_left_margin_4", 0)
        pClockRightMargin = PrefsBridge.getInt("system_ui_statusbar_clock_right_margin_4", 0)
        pClockVerticalOffset = PrefsBridge.getInt("system_ui_statusbar_clock_vertical_offset_4", 12)
        clockAlign = PrefsBridge.getStringAsInt("system_ui_statusbar_clock_double_1", 0)

        getFormatS = PrefsBridge.getString("system_ui_statusbar_clock_editor_s", "HH:mm") ?: "HH:mm"
        getFormatB = PrefsBridge.getString("system_ui_statusbar_clock_editor_b", "HH:mm") ?: "HH:mm"
        getFormatN = PrefsBridge.getString("system_ui_statusbar_clock_editor_n", "") ?: ""
        getFormatP = PrefsBridge.getString("system_ui_statusbar_clock_editor_p", "") ?: ""
        getClockStyle = PrefsBridge.getStringAsInt("system_ui_statusbar_clock_style", 0)

        safeFormatS = safeSplitFirst(getFormatS)
        safeFormatB = safeSplitFirst(getFormatB)
        safeFormatN = safeSplitFirst(getFormatN)
        safeFormatP = safeSplitFirst(getFormatP)
        sClockName = if (getFormatN.isEmpty()) {
            when (getClockStyle) {
                0 -> safeFormatS
                1 -> "$safeFormatS\nM/d E"
                else -> "M/d E\n$safeFormatS"
            }
        } else {
            when (getClockStyle) {
                0 -> safeFormatS
                1 -> "$safeFormatS\n$safeFormatN"
                else -> "$safeFormatN\n$safeFormatS"
            }
        }
    }

    private val prefChangeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        val raw = key?.removePrefix("prefs_key_") ?: return@OnSharedPreferenceChangeListener
        if (!raw.startsWith("system_ui_statusbar_clock_") && raw != "system_ui_disable_clock_synch") {
            return@OnSharedPreferenceChangeListener
        }
        reloadPrefs()
        val mainLooper = Looper.getMainLooper() ?: return@OnSharedPreferenceChangeListener
        val applyAll = Runnable {
            headerSize.refresh(clockSizeB)
            lastMainFormatSec = Long.MIN_VALUE
            mainFormatCache.clear()
            minuteTemplateCache.clear()
            val snapshot = synchronized(allClockViews) { allClockViews.toList() }
            for (clock in snapshot) {
                reapplyStyleForClock(clock)
                secondsFrameCallback.syncClockNow(clock)
            }
        }
        if (Looper.myLooper() == mainLooper) {
            applyAll.run()
        } else {
            Handler(mainLooper).post(applyAll)
        }
    }

    private fun trackClockView(textView: TextView) {
        allClockViews.add(textView)
        secondsFrameCallback.trackPersistentClockView(textView)
    }

    private fun reapplyStyleForClock(textView: TextView) {
        val name = getClockEntryName(textView) ?: return
        val isHide =
            (isHidePClock && name == "pad_clock") || name == "normal_control_center_date_view"
        if (isHide) return
        setMiuiClockStyle(name, textView)
    }

    private fun hookHeaderSize() {
        val name = "com.android.systemui.controlcenter.shade.NotificationHeaderExpandController"
        val owner = loadClassOrNull(name, lpparam.classLoader) ?: return
        val callback = loadClassOrNull("$name\$configurationControllerCallback\$1", lpparam.classLoader)
            ?: return
        val config = callback.declaredMethods.filter { it.name == "onConfigChanged" && it.parameterCount == 1 }
        if (config.isEmpty()) return
        config.createAfterHooks { param ->
            val controller = param.thisObject.getObjectFieldOrNull("this\$0")
            if (controller != null && owner.isInstance(controller)) {
                headerSize.track(controller, clockSizeB)
            }
        }
        owner.declaredConstructors.forEach { constructor ->
            constructor.createAfterHook { param ->
                param.thisObject?.let { headerSize.track(it, clockSizeB) }
            }
        }
    }

    override fun init() {
        reloadPrefs()
        if (isMoreHyperOSVersion(4f)) runCatching { hookHeaderSize() }
        runCatching {
            PrefsBridge.getSharedPreferences()?.registerOnSharedPreferenceChangeListener(prefChangeListener)
        }
        registerHotReloadCleanup {
            runCatching {
                PrefsBridge.getSharedPreferences()?.unregisterOnSharedPreferenceChangeListener(prefChangeListener)
            }
            headerSize.clear()
            secondsFrameCallback.dispose()
            allClockViews.clear()
            lastMainFormatSec = Long.MIN_VALUE
            mainFormatCache.clear()
            minuteTemplateCache.clear()
            if (Looper.myLooper() === Looper.getMainLooper()) clearHeaderWeight()
            else Handler(Looper.getMainLooper()).post { clearHeaderWeight() }
        }
        if (PrefsBridge.getBoolean("system_ui_statusbar_clock_transition_anim", false)) {
            StatusBarClockTransition.init(lpparam.classLoader, lpparam.packageName)
        }
        registerHotReloadCleanup {
            if (formatExecutorHolder.isInitialized()) {
                formatExecutorHolder.value.shutdownNow()
            }
        }

        val restoredClocks = BaseHook.getHotReloadRuntimeState(STATE_CLOCK_VIEWS, List::class.java)
            ?.let { views -> synchronized(views) { views.filterIsInstance<TextView>() } }
            ?: emptyList()
        for (clock in restoredClocks) {
            allClockViews.add(clock)
            clock.post {
                reapplyStyleForClock(clock)
                secondsFrameCallback.syncClockNow(clock)
            }
            val miuiClockName = getClockEntryName(clock)
            val isSec = miuiClockName != null && isSecondClock(miuiClockName)
            if (isSec) {
                runCatching { findMethodInHierarchy(clock.javaClass, "updateTime") }
                    .getOrNull()
                    ?.let { secondsFrameCallback.registerClock(clock, it) }
            }
        }

        Constructors.find(statusBarClass)
            .filterByParamCount(3)
            .filter { constructor ->
                constructor.parameterTypes.firstOrNull() == Context::class.java
            }.first().createAfterHook { param ->
                runCatching {
                    val miuiClock = param.thisObject as TextView
                    trackClockView(miuiClock)
                    val miuiClockName = getClockEntryName(miuiClock)
                        ?: return@createAfterHook

                    val isSec = isSecondClock(miuiClockName)

                    // miuiClockName 内部标签分类如下
                    // clock 竖屏状态栏时钟
                    // big_time 通知中心时钟
                    // horizontal_time 横屏通知中心时钟
                    // date_time 通知中心日期时钟
                    // pad_clock Pad 状态栏日期时钟
                    if (miuiClockName == "pad_clock" && isHidePClock) {
                        miuiClock.apply {
                            setTextSize(
                                TypedValue.COMPLEX_UNIT_DIP,
                                0f
                            )
                            setPaddingRelative(1, 0, 0, 0)
                        }
                    }

                    if (miuiClockName == "clock") {
                        if (getClockStyle != 0) {
                            miuiClock.isSingleLine = false
                            miuiClock.maxLines = 2
                        }
                        avoidanceController.registerClockIfNeeded(miuiClock)
                    }

                    if (isSec) {
                        val updateTimeMethod =
                            updateTimeMethodCache.computeIfAbsent(miuiClock.javaClass) { cls ->
                                runCatching {
                                    findMethodInHierarchy(cls, "updateTime")
                                }.getOrNull()!!
                            }

                        secondsFrameCallback.registerClock(miuiClock, updateTimeMethod)
                    }
                }
            }

        // 设置格式
        statusBarClass.beforeHookMethod("updateTime") {
            runCatching {
                applyMiuiClockStyleAndFormat(it)
            }
        }

        if (!isMoreAndroidVersion(36)) {
            // 在 Android 16 的 OS2.0.230.12.WOCCNXM 版本中，未发现此类名
            mNewClockClass.beforeHookMethod("updateTime") {
                runCatching {
                    applyMiuiClockStyleAndFormat(it)
                }
            }
        }

        // 防止系统在主题/深浅色/字体缩放/DPI 变更时通过 FontSizeUtils.updateFontSize 将双排时钟重置为单排默认字号
        loadClassOrNull("com.android.systemui.FontSizeUtils", lpparam.classLoader)?.let { fsuCls ->
            runCatching {
                fsuCls.declaredMethods.filter {
                    it.name == "updateFontSize" && it.parameterCount >= 1 &&
                        TextView::class.java.isAssignableFrom(it.parameterTypes[0])
                }.createAfterHooks { param ->
                    val tv = param.args[0] as? TextView ?: return@createAfterHooks
                    if (statusBarClass.isInstance(tv)) {
                        trackClockView(tv)
                        reapplyStyleForClock(tv)
                    }
                }
            }
        }

        // 防止 MiuiStatusBarClockController.onMiuiThemeChanged 重置字号和粗细
        loadClassOrNull(
            "com.android.systemui.statusbar.policy.MiuiStatusBarClockController",
            lpparam.classLoader
        )?.let { ctrlCls ->
            runCatching {
                ctrlCls.declaredMethods.filter {
                    it.name.startsWith("onMiuiThemeChanged")
                }.createAfterHooks { param ->
                    val listeners = param.thisObject.getObjectFieldOrNull("mClockListeners") as? Iterable<*>
                        ?: return@createAfterHooks
                    for (item in listeners) {
                        val tv = item as? TextView ?: continue
                        if (statusBarClass.isInstance(tv)) {
                            trackClockView(tv)
                            reapplyStyleForClock(tv)
                        }
                    }
                }
            }
        }

        // 当通知中心头部变为 VISIBLE 时立即同步一次隐藏期间跳过刷新的大时钟/日期时钟，避免首帧旧秒数
        loadClassOrNull(
            "com.android.systemui.controlcenter.shade.NotificationHeaderExpandController\$start\$1\$1",
            lpparam.classLoader
        )?.let { visCls ->
            runCatching {
                visCls.declaredMethods.filter {
                    it.name == "emit" && it.parameterCount == 2
                }.createAfterHooks { param ->
                    val vis = (param.args[0] as? Number)?.toInt() ?: return@createAfterHooks
                    if (vis == View.VISIBLE) {
                        StatusBarRefreshClock.setControlCenterFullyExpanded(false)
                        secondsFrameCallback.refreshShownNow(skipCoveredStatusBar = false)
                        StatusBarRefreshClock.notifyStatusBarVisibilityChanged()
                    }
                }
            }
        }

        // 精确监听控制中心展开进度：仅在完全展开（progress >= 0.999f，顶部小时钟彻底不可见）时暂停隐藏的
        // StatusBarWindowView 时钟刷新；下拉/上滑过渡动画第一帧即恢复实时走秒并立刻同步当前时间，
        // 同时唤醒硬件/网速指示器刷新刚刚变为可见的宿主窗口视图。
        loadClassOrNull(
            "com.android.systemui.controlcenter.shade.ControlCenterHeaderExpandController\$controlCenterCallback\$1",
            lpparam.classLoader
        )?.let { ccCbCls ->
            runCatching {
                ccCbCls.declaredMethods.filter {
                    it.name == "onExpansionChanged" && it.parameterCount == 1
                }.createAfterHooks { param ->
                    val progress = param.args[0] as? Float ?: return@createAfterHooks
                    val prevProgress = lastCcExpansionProgress
                    lastCcExpansionProgress = progress
                    val startedExpanding = prevProgress <= 0.001f && progress > 0.001f
                    val fullyExpanded = progress >= 0.999f
                    val ccHeaderView = if (fullyExpanded) {
                        runCatching {
                            val expandCtrl = param.thisObject.getObjectFieldOrNull("this\$0")
                            val headerCtrl = expandCtrl?.getObjectFieldOrNull("headerController")?.callMethod("get")
                            headerCtrl?.getObjectFieldOrNull("headerView") as? View
                        }.getOrNull()
                    } else null
                    val changed = StatusBarRefreshClock.setControlCenterFullyExpanded(fullyExpanded, ccHeaderView)
                    if (changed) {
                        if (!fullyExpanded) {
                            secondsFrameCallback.refreshShownNow(skipCoveredStatusBar = false, includeHiddenStatusBarClock = true)
                        }
                        StatusBarRefreshClock.notifyStatusBarVisibilityChanged()
                    } else if (startedExpanding || progress <= 0.001f) {
                        StatusBarRefreshClock.notifyStatusBarVisibilityChanged()
                    }
                }
                ccCbCls.declaredMethods.filter {
                    it.name == "onVisibleChanged" && it.parameterCount == 1
                }.createAfterHooks { param ->
                    val visible = param.args[0] as? Boolean ?: return@createAfterHooks
                    if (!visible && StatusBarRefreshClock.setControlCenterFullyExpanded(false)) {
                        secondsFrameCallback.refreshShownNow(skipCoveredStatusBar = false, includeHiddenStatusBarClock = true)
                    }
                    StatusBarRefreshClock.notifyStatusBarVisibilityChanged()
                }
                ccCbCls.declaredMethods.filter {
                    it.name == "onAppearanceChanged" && it.parameterCount == 2
                }.createAfterHooks { param ->
                    val expanded = param.args[0] as? Boolean ?: return@createAfterHooks
                    if (!expanded && StatusBarRefreshClock.setControlCenterFullyExpanded(false)) {
                        secondsFrameCallback.refreshShownNow(skipCoveredStatusBar = false, includeHiddenStatusBarClock = true)
                    }
                    StatusBarRefreshClock.notifyStatusBarVisibilityChanged()
                }
            }
        }

        // 兜底：状态栏恢复显示时也确保解除控制中心遮挡态并同步时钟与所有指示器
        val collapsedCls = loadClassOrNull(
            "com.android.systemui.statusbar.phone.MiuiCollapsedStatusBarFragment",
            lpparam.classLoader
        ) ?: loadClassOrNull(
            "com.android.systemui.statusbar.phone.CollapsedStatusBarFragment",
            lpparam.classLoader
        )
        collapsedCls?.let { cls ->
            runCatching {
                cls.declaredMethods.filter {
                    it.name == "showClock" || it.name == "showSystemIconArea"
                }.createAfterHooks {
                    StatusBarRefreshClock.setControlCenterFullyExpanded(false)
                    secondsFrameCallback.refreshShownNow(skipCoveredStatusBar = false, includeHiddenStatusBarClock = true)
                    StatusBarRefreshClock.notifyStatusBarVisibilityChanged()
                }
            }
        }

        avoidanceController.init()
    }

    private fun isSecondClock(miuiClockName: String): Boolean {
        return (ssRegex.containsMatchIn(getFormatS) && isSync && miuiClockName == "clock") ||
            (ssRegex.containsMatchIn(getFormatS) && !isSync && (miuiClockName == "clock" || miuiClockName == "big_time")) ||
            (ssRegex.containsMatchIn(getFormatB) && isSync && miuiClockName == "big_time") ||
            (ssRegex.containsMatchIn(getFormatN) && miuiClockName == "date_time") ||
            (ssRegex.containsMatchIn(getFormatP) && miuiClockName == "pad_clock")
    }

    private fun applyMiuiClockStyleAndFormat(hook: HookParam) {
        val textV = hook.thisObject as TextView
        trackClockView(textV)
        val context = textV.context
        val miuiClockName = getClockEntryName(textV) ?: return
        val isHide =
            (isHidePClock && miuiClockName == "pad_clock") || miuiClockName == "normal_control_center_date_view"
        val isEmpty =
            (getFormatN.isEmpty() && miuiClockName == "date_time") ||
                (getFormatP.isEmpty() && miuiClockName == "pad_clock") ||
                miuiClockName == "horizontal_time"

        if (isHide) return
        setMiuiClockStyle(miuiClockName, textV)

        if (isEmpty) return
        setMiuiClockFormat(context, miuiClockName, textV)
        hook.result = null
    }

    private fun setMiuiClockStyle(name: String, text: TextView) {
        val isSmallDate = name == "date_time" || name == "horizontal_time"
        val usePaintBold = name == "big_time" && useHeaderWeight
        if (usePaintBold) setHeaderWeight(text, bBold)
        val shouldUseBold =
            (sBold && name == "clock") ||
                (bBold && name == "big_time" && !usePaintBold) ||
                (nBold && isSmallDate) ||
                (pBold && name == "pad_clock")

        val expectedTextSize = when {
            clockSizeS != 12 && name == "clock" -> clockSizeS.toFloat()
            clockSizeB != 50 && name == "big_time" -> clockSizeB.toFloat()
            clockSizeN != 12 && isSmallDate -> clockSizeN.toFloat()
            clockSizeP != 12 && name == "pad_clock" -> clockSizeP.toFloat()
            else -> -1f
        }

        if (name == "clock") {
            val wantMultiLine = getClockStyle != 0
            if (wantMultiLine && text.isSingleLine) {
                text.isSingleLine = false
                text.maxLines = 2
            } else if (!wantMultiLine && !text.isSingleLine) {
                text.isSingleLine = true
            }
        }

        val expectedAlign = if (getClockStyle != 0 && name == "clock") {
            when (clockAlign) {
                1 -> View.TEXT_ALIGNMENT_CENTER
                2 -> View.TEXT_ALIGNMENT_TEXT_END
                else -> View.TEXT_ALIGNMENT_TEXT_START
            }
        } else null

        val expectedLineSpacingMult =
            if (getClockStyle != 0 && name == "clock") clockTextSpacing * 0.05f else null

        val left = when (name) {
            "clock" -> dp2px(sClockLeftMargin.toFloat())
            "big_time" -> dp2px(bClockLeftMargin.toFloat())
            "pad_clock" -> dp2px(pClockLeftMargin.toFloat())
            else -> dp2px(nClockLeftMargin.toFloat())
        }
        val right = when (name) {
            "clock" -> dp2px(sClockRightMargin.toFloat())
            "big_time" -> dp2px(bClockRightMargin.toFloat())
            "pad_clock" -> dp2px(pClockRightMargin.toFloat())
            else -> dp2px(nClockRightMargin.toFloat())
        }
        val top = when (name) {
            "clock" -> if (sClockVerticalOffset != 12) dp2px((sClockVerticalOffset - 12) * 0.5f) else 0
            "big_time" -> if (bClockVerticalOffset != 12) dp2px((bClockVerticalOffset - 12) * 0.5f) else 0
            "pad_clock" -> if (pClockVerticalOffset != 12) dp2px((pClockVerticalOffset - 12) * 0.5f) else 0
            else -> if (nClockVerticalOffset != 12) dp2px((nClockVerticalOffset - 12) * 0.5f) else 0
        }

        if (shouldUseBold) {
            if (text.typeface?.isBold != true) {
                text.typeface = Typeface.DEFAULT_BOLD
            }
        } else if (!usePaintBold && text.typeface === Typeface.DEFAULT_BOLD) {
            text.typeface = Typeface.DEFAULT
        }

        if (expectedTextSize > 0f) {
            val expectedPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                expectedTextSize,
                text.resources.displayMetrics
            )
            if (Math.abs(text.textSize - expectedPx) > 0.5f) {
                text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, expectedTextSize)
            }
        }

        if (name == "clock" && isMoreHyperOSVersion(4f)) {
            clockLineAlignment.apply(text, expectedAlign)
        } else if (expectedAlign != null && text.textAlignment != expectedAlign) {
            text.textAlignment = expectedAlign
        }

        if (expectedLineSpacingMult != null && Math.abs(text.lineSpacingMultiplier - expectedLineSpacingMult) > 0.005f) {
            text.setLineSpacing(0f, expectedLineSpacingMult)
        }

        if (text.paddingStart != left || text.paddingTop != top || text.paddingEnd != right || text.paddingBottom != 0) {
            text.setPaddingRelative(left, top, right, 0)
        }

        if (name == "clock") {
            if (fixedWidth > 30) {
                val expectedWidth = (text.resources.displayMetrics.density * fixedWidth).toInt()
                if (expectedWidth > 0 && text.width != expectedWidth) {
                    val lp = text.layoutParams
                    if (lp != null && lp.width != expectedWidth) {
                        lp.width = expectedWidth
                        text.layoutParams = lp
                    } else if (lp == null) {
                        text.width = expectedWidth
                    }
                }
            } else {
                val lp = text.layoutParams
                if (lp != null && lp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
                    lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
                    text.layoutParams = lp
                }
            }
        }
    }

    private fun findCalendarFormat(calendarClass: Class<*>): Method? {
        fun find(patternType: Class<*>) = findMethodInHierarchy(
            calendarClass,
            "format",
            Context::class.java,
            StringBuilder::class.java,
            patternType
        )

        // 澎湃 OS 4 的日历可用 CharSequence 接收格式串。按实际声明查找后复用已有缓存。
        if (isMoreHyperOSVersion(4f)) {
            find(CharSequence::class.java)?.let { return it }
        }
        return find(StringBuilder::class.java)
    }

    private fun setMiuiClockFormat(context: Context?, name: String, textV: TextView?) {
        if (context == null || textV == null) return

        // 尝试从缓存获取 controller / calendar / method
        val cached = clockDataCache[textV]
        val cachedData = runCatching {
            if (cached != null) return@runCatching cached
            // 通过反射取 controller & calendar，仅在首次或缓存失效时执行
            val controller =
                textV.getObjectField("mMiuiStatusBarClockController") ?: return@runCatching null
            val calendar = controller.getObjectField("mCalendar") ?: return@runCatching null
            val calClass = calendar.javaClass
            val setTime = findMethodInHierarchy(calClass, "setTimeInMillis", Long::class.java)
            val format = findCalendarFormat(calClass)
            val cd = CachedClockData(
                WeakReference(controller),
                WeakReference(calendar),
                calClass,
                setTime,
                format
            )
            clockDataCache[textV] = cd
            cd
        }.getOrNull() ?: return

        val pattern = when (name) {
            "clock" -> sClockName
            "big_time" -> if (isSync) safeFormatB else safeFormatS
            "pad_clock" -> safeFormatP
            else -> safeFormatN
        }

        val calendarObj = cachedData.calendarRef.get() ?: run {
            clockDataCache.remove(textV)
            return
        }
        val setTimeMethod = cachedData.setTimeMethod
        val formatMethod = cachedData.formatMethod

        if (name == "clock" && avoidIsland && fixedWidth <= 30) {
            val session = ClockFormatSession(context, textV, calendarObj, setTimeMethod, formatMethod)
            if (avoidanceController.submitClockFormat(session, formatExecutor) {
                    clockDataCache.remove(textV)
                }
            ) {
                return
            }
        }

        if (Looper.myLooper() == Looper.getMainLooper()) {
            try {
                val now = System.currentTimeMillis()
                val nowSec = now / 1000L
                if (nowSec != lastMainFormatSec) {
                    lastMainFormatSec = nowSec
                    mainFormatCache.clear()
                }
                val cachedText = mainFormatCache[pattern]
                val finalText = if (cachedText != null) {
                    cachedText
                } else {
                    formatMainThreadWithMinuteCache(
                        context = context,
                        calendarObj = calendarObj,
                        setTimeMethod = setTimeMethod,
                        formatMethod = formatMethod,
                        pattern = pattern,
                        now = now
                    ).also { mainFormatCache[pattern] = it }
                }
                if (!TextUtils.equals(textV.text, finalText)) {
                    StatusBarRefreshClock.setTextPreservingLayout(textV, finalText)
                }
            } catch (_: Throwable) {
                clockDataCache.remove(textV)
            }
            return
        }

        val localFormatSb = StringBuilder(pattern)
        formatExecutor.submit {
            try {
                val now = System.currentTimeMillis()
                if (setTimeMethod != null) {
                    setTimeMethod.isAccessible = true
                    setTimeMethod.invoke(calendarObj, now)
                } else {
                    calendarObj.callMethod("setTimeInMillis", now)
                }

                val tb = StringBuilder(128)
                if (formatMethod != null) {
                    formatMethod.isAccessible = true
                    formatMethod.invoke(calendarObj, context, tb, localFormatSb)
                } else {
                    calendarObj.callMethod("format", context, tb, localFormatSb)
                }
                val finalText = tb.toString()
                textV.post {
                    if (!TextUtils.equals(textV.text, finalText)) {
                        StatusBarRefreshClock.setTextPreservingLayout(textV, finalText)
                    }
                }
            } catch (_: Throwable) {
                clockDataCache.remove(textV)
            }
        }
    }


    private fun findSimpleSecondTokenIndex(pattern: String): Int {
        val idx = pattern.indexOf("ss")
        if (idx < 0) return -1
        if (pattern.indexOf("ss", idx + 2) >= 0) return -1
        if (pattern.indexOf('S') >= 0) return -1
        var quotesBefore = 0
        for (i in 0 until pattern.length) {
            val c = pattern[i]
            if (i < idx && c == '\'') quotesBefore++
            if (c == 's' && i != idx && i != idx + 1) return -1
        }
        return if ((quotesBefore and 1) == 0) idx else -1
    }

    private fun formatMainThreadWithMinuteCache(
        context: Context,
        calendarObj: Any,
        setTimeMethod: Method?,
        formatMethod: Method?,
        pattern: String,
        now: Long
    ): String {
        val ssIdx = findSimpleSecondTokenIndex(pattern)
        if (ssIdx >= 0) {
            val offsetMs = TimeZone.getDefault().getOffset(now)
            val minuteKey = (now + offsetMs) / 60_000L
            val localeHash = Locale.getDefault().hashCode()
            val is24Hour = DateFormat.is24HourFormat(context)
            var tmpl = minuteTemplateCache[pattern]
            if (tmpl == null || tmpl.minuteKey != minuteKey || tmpl.localeHash != localeHash || tmpl.is24Hour != is24Hour) {
                if (setTimeMethod != null) {
                    setTimeMethod.isAccessible = true
                    setTimeMethod.invoke(calendarObj, now)
                } else {
                    calendarObj.callMethod("setTimeInMillis", now)
                }
                mainFormatPatternSb.setLength(0)
                mainFormatPatternSb.append(pattern, 0, ssIdx)
                mainFormatPatternSb.append(SEC_SENTINEL)
                mainFormatPatternSb.append(pattern, ssIdx + 2, pattern.length)
                mainFormatOutSb.setLength(0)
                if (formatMethod != null) {
                    formatMethod.isAccessible = true
                    formatMethod.invoke(calendarObj, context, mainFormatOutSb, mainFormatPatternSb)
                } else {
                    calendarObj.callMethod("format", context, mainFormatOutSb, mainFormatPatternSb)
                }
                val formatted = mainFormatOutSb.toString()
                val pos = formatted.indexOf(SEC_SENTINEL)
                if (pos >= 0 && formatted.indexOf(SEC_SENTINEL, pos + 1) < 0) {
                    tmpl = MinuteSecondTemplate(minuteKey, localeHash, is24Hour, formatted, pos)
                    minuteTemplateCache[pattern] = tmpl
                } else {
                    tmpl = null
                }
            }
            if (tmpl != null) {
                val sec = Math.floorMod(now / 1000L, 60L).toInt()
                mainFormatOutSb.setLength(0)
                mainFormatOutSb.append(tmpl.template, 0, tmpl.secPos)
                mainFormatOutSb.append(('0'.code + sec / 10).toChar())
                mainFormatOutSb.append(('0'.code + sec % 10).toChar())
                mainFormatOutSb.append(tmpl.template, tmpl.secPos + 1, tmpl.template.length)
                return mainFormatOutSb.toString()
            }
        }

        if (setTimeMethod != null) {
            setTimeMethod.isAccessible = true
            setTimeMethod.invoke(calendarObj, now)
        } else {
            calendarObj.callMethod("setTimeInMillis", now)
        }
        mainFormatPatternSb.setLength(0)
        mainFormatPatternSb.append(pattern)
        mainFormatOutSb.setLength(0)
        if (formatMethod != null) {
            formatMethod.isAccessible = true
            formatMethod.invoke(calendarObj, context, mainFormatOutSb, mainFormatPatternSb)
        } else {
            calendarObj.callMethod("format", context, mainFormatOutSb, mainFormatPatternSb)
        }
        return mainFormatOutSb.toString()
    }

    internal fun syncClockNow(clock: TextView) {
        secondsFrameCallback.syncClockNow(clock)
    }

    private fun safeSplitFirst(str: String?): String {
        return str?.split("\n")?.firstOrNull() ?: ""
    }

    internal fun triggerClockUpdateTime(clock: TextView) {
        val method = updateTimeMethodCache[clock.javaClass]
            ?: runCatching { findMethodInHierarchy(clock.javaClass, "updateTime") }.getOrNull()?.also {
                it.isAccessible = true
                updateTimeMethodCache.putIfAbsent(clock.javaClass, it)
            }
            ?: return
        runCatching { method.invoke(clock) }
    }

    internal fun invokeCalendarSetTime(
        calendarObj: Any,
        setTimeMethod: Method?,
        timeMillis: Long
    ) {
        if (setTimeMethod != null) {
            setTimeMethod.isAccessible = true
            setTimeMethod.invoke(calendarObj, timeMillis)
        } else {
            calendarObj.callMethod("setTimeInMillis", timeMillis)
        }
    }

    internal fun invokeCalendarFormat(
        calendarObj: Any,
        formatMethod: Method?,
        context: Context,
        formatSb: StringBuilder
    ): String {
        val tb = StringBuilder(128)
        if (formatMethod != null) {
            formatMethod.isAccessible = true
            formatMethod.invoke(calendarObj, context, tb, formatSb)
        } else {
            calendarObj.callMethod("format", context, tb, formatSb)
        }
        return tb.toString()
    }

    internal fun findFieldInHierarchy(cls: Class<*>, name: String): Field? {
        var c: Class<*>? = cls
        while (c != null) {
            try {
                return c.getDeclaredField(name)
            } catch (_: NoSuchFieldException) {
            }
            c = c.superclass
        }
        return null
    }

    internal fun updateHotReloadViewState(key: String, textView: TextView, add: Boolean) {
        val views = getHotReloadClockList(key)
        synchronized(views) {
            if (add) {
                if (!views.contains(textView)) {
                    views.add(textView)
                }
            } else {
                views.remove(textView)
                BaseHook.putHotReloadRuntimeState(key, if (views.isEmpty()) null else views)
            }
        }
    }

    internal fun getHotReloadClockViews(key: String): List<TextView> {
        val existing = BaseHook.getHotReloadRuntimeState(key, List::class.java) ?: return emptyList()
        return synchronized(existing) { existing.filterIsInstance<TextView>() }
    }

    @Suppress("UNCHECKED_CAST")
    private fun getHotReloadClockList(key: String): MutableList<TextView> {
        val existing = BaseHook.getHotReloadRuntimeState(key, List::class.java)
        if (existing is MutableList<*>) {
            return existing as MutableList<TextView>
        }
        return Collections.synchronizedList(ArrayList<TextView>()).also {
            BaseHook.putHotReloadRuntimeState(key, it)
        }
    }

    internal fun runOnMainThread(block: () -> Unit) {
        val mainLooper = Looper.getMainLooper()
        if (mainLooper == null) {
            runCatching { block() }
            return
        }
        if (mainLooper == Looper.myLooper()) {
            block()
            return
        }
        Handler(mainLooper).post { runCatching { block() } }
    }

    internal fun findMethodInHierarchy(
        cls: Class<*>,
        name: String,
        vararg params: Class<*>
    ): Method? {
        var c: Class<*>? = cls
        while (c != null) {
            try {
                val m = c.getDeclaredMethod(name, *params)
                return m
            } catch (_: NoSuchMethodException) {
                // continue to superclass
            }
            c = c.superclass
        }
        return null
    }

    private class SecondsFrameCallback {
        private val clockMap = ConcurrentHashMap<TextView, Method>()

        @Volatile
        private var active = false

        @Volatile
        private var appContext: Context? = null

        @Volatile
        private var tickListenerRegistered = false

        private val frameTickListener = object : StatusBarRefreshClock.FrameTickListener {
            override fun getIntervalMs(): Long {
                return if (active && clockMap.isNotEmpty()) 1000L else 0L
            }

            override fun onFrameTick(nowMs: Long, alignedBoundaryMs: Long) {
                if (!active || clockMap.isEmpty()) return
                refreshShownNow(skipCoveredStatusBar = true)
            }
        }

        fun syncClockNow(clock: TextView) {
            val method = clockMap[clock]
                ?: updateTimeMethodCache[clock.javaClass]
                ?: runCatching { findMethodInHierarchy(clock.javaClass, "updateTime") }.getOrNull()?.also {
                    updateTimeMethodCache[clock.javaClass] = it
                }
                ?: return
            runCatching {
                method.isAccessible = true
                method.invoke(clock)
            }
        }

        fun refreshShownNow(
            skipCoveredStatusBar: Boolean = false,
            includeHiddenStatusBarClock: Boolean = false
        ) {
            if (clockMap.isEmpty()) return
            val ghostSourceClock = StatusBarClockTransition.getGhostSourceClock()
            val ccCovering = skipCoveredStatusBar && ghostSourceClock == null &&
                StatusBarRefreshClock.isControlCenterCoveringStatusBar()
            for (entry in clockMap) {
                val view = entry.key
                val method = entry.value
                val isGhostSource = view === ghostSourceClock
                val isStatusBarClock = view.rootView?.javaClass?.simpleName == "StatusBarWindowView"
                if (!isGhostSource && !(includeHiddenStatusBarClock && isStatusBarClock)) {
                    if (!view.isAttachedToWindow || !view.isShown) continue
                    if (ccCovering && isStatusBarClock) {
                        continue
                    }
                }
                if (!avoidanceController.shouldTickSeconds(view)) continue
                runCatching {
                    method.invoke(view)
                }
            }
            StatusBarClockTransition.syncGhostTextIfVisible()
        }

        /**
         * Register on the shared main-thread Choreographer ticker after the first clock is
         * registered. Safe to call from any thread.
         */
        fun start() {
            runOnMainThread {
                if (clockMap.isEmpty()) return@runOnMainThread
                active = true
                if (!tickListenerRegistered) {
                    tickListenerRegistered = true
                    StatusBarRefreshClock.registerFrameTickListener(appContext, frameTickListener)
                }
            }
        }

        fun dispose() {
            StatusBarRefreshClock.unregisterFrameTickListener(frameTickListener)
            tickListenerRegistered = false
            active = false
            appContext = null
            clockMap.clear()
        }

        @Synchronized
        private fun ensureScreenTracking(context: Context) {
            val appCtx = context.applicationContext ?: context
            if (appContext == null) {
                appContext = appCtx
            }
        }

        fun registerClock(textView: TextView, updateTimeMethod: Method) {
            updateTimeMethod.isAccessible = true
            if (clockMap.putIfAbsent(textView, updateTimeMethod) != null) return
            addClockViewState(textView)
            ensureScreenTracking(textView.context)
            start()
            val listener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {}

                override fun onViewDetachedFromWindow(v: View) {
                    clockMap.remove(v)
                    removeClockViewState(textView)
                    v.removeOnAttachStateChangeListener(this)
                }
            }
            textView.addOnAttachStateChangeListener(listener)
            BaseHook.registerHotReloadCleanup {
                textView.removeOnAttachStateChangeListener(listener)
            }
        }

        fun trackPersistentClockView(textView: TextView) {
            addClockViewState(textView)
        }

        private fun addClockViewState(textView: TextView) {
            val views = getClockViews()
            synchronized(views) {
                if (!views.contains(textView)) {
                    views.add(textView)
                }
            }
        }

        private fun removeClockViewState(textView: TextView) {
            val views = getClockViews()
            synchronized(views) {
                views.remove(textView)
                if (views.isEmpty()) {
                    BaseHook.putHotReloadRuntimeState(STATE_CLOCK_VIEWS, null)
                } else {
                    BaseHook.putHotReloadRuntimeState(STATE_CLOCK_VIEWS, views)
                }
            }
        }

        @Suppress("UNCHECKED_CAST")
        private fun getClockViews(): MutableList<TextView> {
            val existing = BaseHook.getHotReloadRuntimeState(STATE_CLOCK_VIEWS, List::class.java)
            if (existing is MutableList<*>) {
                return existing as MutableList<TextView>
            }
            return Collections.synchronizedList(ArrayList<TextView>()).also {
                BaseHook.putHotReloadRuntimeState(STATE_CLOCK_VIEWS, it)
            }
        }

        /**
         * Run [block] on the main thread. Falls back to an inline call when the Looper is
         * already ours; otherwise posts (and falls back to [Choreographer]'s own post path if
         * the main Looper is not ready yet, which can happen during very early boot).
         */
        private fun runOnMainThread(block: () -> Unit) {
            val mainLooper = Looper.getMainLooper()
            if (mainLooper == null) {
                // Main Looper unavailable (extremely early boot): defer via the handler-less
                // path instead of throwing on this thread.
                runCatching { block() }
                return
            }
            if (mainLooper == Looper.myLooper()) {
                block()
                return
            }
            Handler(mainLooper).post { runCatching { block() } }
        }
    }
}
