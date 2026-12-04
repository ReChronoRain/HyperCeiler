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
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion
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

    private data class StyleSnapshot(
        val bold: Boolean,
        val textSize: Float,
        val textAlignment: Int,
        val lineSpacingMult: Float,
        val paddingLeft: Int,
        val paddingTop: Int,
        val paddingRight: Int,
        val width: Int
    )

    private val styleSnapshotMap: MutableMap<TextView, StyleSnapshot> =
        Collections.synchronizedMap(WeakHashMap())

    private val sBold by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_clock_bold")
    }
    private val bBold by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_clock_big_bold")
    }
    private val nBold by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_clock_small_bold")
    }
    private val pBold by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_clock_pad_bold")
    }
    private val isSync by lazy {
        PrefsBridge.getBoolean("system_ui_disable_clock_synch")
    }
    private val isHidePClock by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_clock_pad_hide")
    }
    private val clockSizeS by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_size_1", 12)
    }
    private val clockSizeB by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_size_2", 50)
    }
    private val clockSizeN by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_size_3", 12)
    }
    private val clockSizeP by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_size_4", 12)
    }
    private val clockTextSpacing by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_double_spacing_margin_1", 16)
    }
    private val sClockLeftMargin by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_left_margin_1", 0)
    }
    private val sClockRightMargin by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_right_margin_1", 0)
    }
    private val sClockVerticalOffset by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_vertical_offset_1", 12)
    }
    private val fixedWidth by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_fixedcontent_width_1", 30)
    }
    private val bClockLeftMargin by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_left_margin_2", 0)
    }
    private val bClockRightMargin by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_right_margin_2", 0)
    }
    private val bClockVerticalOffset by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_vertical_offset_2", 12)
    }
    private val nClockLeftMargin by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_left_margin_3", 0)
    }
    private val nClockRightMargin by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_right_margin_3", 0)
    }
    private val nClockVerticalOffset by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_vertical_offset_3", 12)
    }
    private val pClockLeftMargin by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_left_margin_4", 0)
    }
    private val pClockRightMargin by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_right_margin_4", 0)
    }
    private val pClockVerticalOffset by lazy {
        PrefsBridge.getInt("system_ui_statusbar_clock_vertical_offset_4", 12)
    }
    private val clockAlign by lazy {
        PrefsBridge.getStringAsInt("system_ui_statusbar_clock_double_1", 0)
    }

    // 时钟格式
    private val getFormatS by lazy {
        PrefsBridge.getString("system_ui_statusbar_clock_editor_s", "HH:mm")
    }
    private val getFormatB by lazy {
        PrefsBridge.getString("system_ui_statusbar_clock_editor_b", "HH:mm")
    }
    private val getFormatN by lazy {
        PrefsBridge.getString("system_ui_statusbar_clock_editor_n", "")
    }
    private val getFormatP by lazy {
        PrefsBridge.getString("system_ui_statusbar_clock_editor_p", "")
    }
    private val getClockStyle by lazy {
        PrefsBridge.getStringAsInt("system_ui_statusbar_clock_style", 0)
    }

    private val safeFormatS by lazy {
        safeSplitFirst(getFormatS)
    }
    private val safeFormatB by lazy {
        safeSplitFirst(getFormatB)
    }
    private val safeFormatN by lazy {
        safeSplitFirst(getFormatN)
    }
    private val safeFormatP by lazy {
        safeSplitFirst(getFormatP)
    }
    private val sClockName by lazy {
        if (getFormatN.isNullOrEmpty()) {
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

    override fun init() {
        registerHotReloadCleanup {
            secondsFrameCallback.dispose()
            lastMainFormatSec = Long.MIN_VALUE
            mainFormatCache.clear()
            minuteTemplateCache.clear()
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
            if (fixedWidth <= 30) {
                val resName = runCatching { clock.resources.getResourceEntryName(clock.id) }.getOrNull()
                if (resName == "clock") {
                    clock.post {
                        val lp = clock.layoutParams
                        if (lp != null && lp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
                            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
                            clock.layoutParams = lp
                        }
                    }
                }
            }
            runCatching { findMethodInHierarchy(clock.javaClass, "updateTime") }
                .getOrNull()
                ?.let { secondsFrameCallback.registerClock(clock, it) }
        }

        Constructors.find(statusBarClass)
            .filterByParamCount(3)
            .filter { constructor ->
                constructor.parameterTypes.firstOrNull() == Context::class.java
            }.first().createAfterHook { param ->
                runCatching {
                    val miuiClock = param.thisObject as TextView
                    val miuiClockName = miuiClock.resources.getResourceEntryName(miuiClock.id)
                        ?: return@createAfterHook

                    val isSec = setOf(
                        ssRegex.containsMatchIn(getFormatS) && isSync && miuiClockName == "clock",
                        ssRegex.containsMatchIn(getFormatS) && !isSync && miuiClockName in setOf(
                            "clock",
                            "big_time"
                        ),
                        ssRegex.containsMatchIn(getFormatB) && isSync && miuiClockName == "big_time",
                        ssRegex.containsMatchIn(getFormatN) && miuiClockName == "date_time",
                        ssRegex.containsMatchIn(getFormatP) && miuiClockName == "pad_clock"
                    ).any { it }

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

                    if (getClockStyle != 0 && miuiClockName == "clock")
                        miuiClock.isSingleLine = false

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
                    } else if (progress <= 0.001f) {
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
    }

    private fun applyMiuiClockStyleAndFormat(hook: HookParam) {
        val textV = hook.thisObject as TextView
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
        val shouldUseBold =
            (sBold && name == "clock") ||
                (bBold && name == "big_time") ||
                (nBold && isSmallDate) ||
                (pBold && name == "pad_clock")

        val expectedTextSize = when {
            clockSizeS != 12 && name == "clock" -> clockSizeS.toFloat()
            // TODO：通知中心大时钟无法调整字体大小，待排查
            clockSizeB != 50 && name == "big_time" -> clockSizeB.toFloat()
            clockSizeN != 12 && isSmallDate -> clockSizeN.toFloat()
            clockSizeP != 12 && name == "pad_clock" -> clockSizeP.toFloat()
            else -> -1f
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
        if (name == "clock" && fixedWidth <= 30) {
            val lp = text.layoutParams
            if (lp != null && lp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
                lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
                text.layoutParams = lp
            }
        }

        val expectedWidth = if (name == "clock" && fixedWidth > 30) {
            (text.resources.displayMetrics.density * fixedWidth).toInt()
        } else ViewGroup.LayoutParams.WRAP_CONTENT

        val old = styleSnapshotMap[text]
        val newSnapshot = StyleSnapshot(
            bold = shouldUseBold,
            textSize = if (expectedTextSize > 0) expectedTextSize else text.textSize,
            textAlignment = expectedAlign ?: text.textAlignment,
            lineSpacingMult = expectedLineSpacingMult ?: 0.8f,
            paddingLeft = left,
            paddingTop = top,
            paddingRight = right,
            width = expectedWidth
        )

        if (old == newSnapshot) return

        if (newSnapshot.bold) text.typeface = Typeface.DEFAULT_BOLD
        if (expectedTextSize > 0) text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, expectedTextSize)
        if (expectedAlign != null) text.textAlignment = expectedAlign
        if (expectedLineSpacingMult != null) text.setLineSpacing(0f, expectedLineSpacingMult)
        text.setPaddingRelative(left, top, right, 0)
        if (name == "clock" && fixedWidth > 30 && expectedWidth != text.width && expectedWidth > 0) {
            text.width = expectedWidth
        }

        styleSnapshotMap[text] = newSnapshot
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
            val format = findMethodInHierarchy(
                calClass,
                "format",
                Context::class.java,
                StringBuilder::class.java,
                StringBuilder::class.java
            )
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

    private fun findMethodInHierarchy(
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
