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

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.TextUtils
import android.util.TypedValue
import android.view.Choreographer
import android.view.View
import android.widget.TextView
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.support.ClockFormatSession
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.support.ClockIslandAvoidanceController
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.support.ClockIslandAvoidancePolicy
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px
import com.sevtinge.hyperceiler.libhook.utils.hookapi.LazyClass.mNewClockClass
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.core.java.Constructors
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.beforeHookMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

object StatusBarClockNew : BaseHook() {
    private const val STATE_CLOCK_VIEWS = "StatusBarClockNew.clockViews"
    private const val CLOCK_VIEW_NAME = "clock"
    private const val BIG_TIME_VIEW_NAME = "big_time"
    private const val PAD_CLOCK_VIEW_NAME = "pad_clock"
    private const val DATE_TIME_VIEW_NAME = "date_time"
    private const val UPDATE_TIME_METHOD_NAME = "updateTime"

    private val statusBarClass by lazy {
        loadClass("com.android.systemui.statusbar.views.MiuiClock")
    }

    private val secondsFrameCallback = SecondsFrameCallback()

    private val updateTimeMethodCache = ConcurrentHashMap<Class<*>, Method>()

    private val formatExecutorHolder = lazy { Executors.newSingleThreadExecutor() }

    private val formatExecutor: ExecutorService
        get() = formatExecutorHolder.value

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

    private val avoidIsland by lazy {
        PrefsBridge.getBoolean("system_ui_statusbar_clock_avoid_island", false)
    }

    private val avoidanceController = ClockIslandAvoidanceController(
        isConfigured = { isMoreHyperOSVersion(3f) && avoidIsland && fixedWidth <= 30 },
        baseFormatProvider = { sClockName }
    )

    override fun init() {
        registerHotReloadCleanup { secondsFrameCallback.dispose() }
        registerHotReloadCleanup {
            if (formatExecutorHolder.isInitialized()) {
                formatExecutorHolder.value.shutdownNow()
            }
        }

        val restoredClocks = getHotReloadClockViews(STATE_CLOCK_VIEWS)
        for (clock in restoredClocks) {
            val name = resolveClockEntryName(clock) ?: continue
            if (!shouldTickClockName(name)) {
                updateHotReloadViewState(STATE_CLOCK_VIEWS, clock, add = false)
                continue
            }
            findUpdateTimeMethod(clock.javaClass)
                ?.let { secondsFrameCallback.registerClock(clock, it) }
        }

        Constructors.find(statusBarClass)
            .filterByParamCount(3)
            .filter { constructor ->
                constructor.parameterTypes.firstOrNull() == Context::class.java
            }.first().createAfterHook { param ->
                runCatching {
                    val miuiClock = param.thisObject as TextView
                    val miuiClockName = resolveClockEntryName(miuiClock)
                        ?: return@createAfterHook

                    val isSec = shouldTickClockName(miuiClockName)

                    // miuiClockName 内部标签分类如下
                    // clock 竖屏状态栏时钟
                    // big_time 通知中心时钟
                    // horizontal_time 横屏通知中心时钟
                    // date_time 通知中心日期时钟
                    // pad_clock Pad 状态栏日期时钟
                    if (miuiClockName == PAD_CLOCK_VIEW_NAME && isHidePClock) {
                        miuiClock.apply {
                            setTextSize(
                                TypedValue.COMPLEX_UNIT_DIP,
                                0f
                            )
                            setPaddingRelative(1, 0, 0, 0)
                        }
                    }

                    if (miuiClockName == CLOCK_VIEW_NAME) {
                        if (getClockStyle != 0) {
                            miuiClock.isSingleLine = false
                            miuiClock.maxLines = 2
                        }
                        avoidanceController.registerClockIfNeeded(miuiClock)
                    }

                    if (isSec) {
                        findUpdateTimeMethod(miuiClock.javaClass)?.let { updateTimeMethod ->
                            secondsFrameCallback.registerClock(miuiClock, updateTimeMethod)
                        }
                    }
                }
            }

        // 设置格式
        statusBarClass.beforeHookMethod(UPDATE_TIME_METHOD_NAME) {
            runCatching {
                applyMiuiClockStyleAndFormat(it)
            }
        }

        if (!isMoreAndroidVersion(36)) {
            // 在 Android 16 的 OS2.0.230.12.WOCCNXM 版本中，未发现此类名
            mNewClockClass.beforeHookMethod(UPDATE_TIME_METHOD_NAME) {
                runCatching {
                    applyMiuiClockStyleAndFormat(it)
                }
            }
        }

        avoidanceController.init()
    }

    private fun applyMiuiClockStyleAndFormat(hook: HookParam) {
        val textV = hook.thisObject as TextView
        val context = textV.context
        val miuiClockName = textV.resources.getResourceEntryName(textV.id) ?: return
        val isHide =
            (isHidePClock && miuiClockName == PAD_CLOCK_VIEW_NAME) || miuiClockName == "normal_control_center_date_view"
        val isEmpty = setOf(
            getFormatN.isEmpty() && miuiClockName == DATE_TIME_VIEW_NAME,
            getFormatP.isEmpty() && miuiClockName == PAD_CLOCK_VIEW_NAME,
            miuiClockName == "horizontal_time"
        ).any { it }

        if (isHide) return
        setMiuiClockStyle(miuiClockName, textV)

        if (isEmpty) return
        setMiuiClockFormat(context, miuiClockName, textV)
        hook.result = null
    }

    private fun setMiuiClockStyle(name: String, text: TextView) {
        if (getClockStyle != 0 && name == CLOCK_VIEW_NAME && text.maxLines != 2) {
            text.isSingleLine = false
            text.maxLines = 2
        }

        val shouldUseBold = setOf(
            sBold && name == CLOCK_VIEW_NAME,
            bBold && name == BIG_TIME_VIEW_NAME,
            nBold && name in setOf(DATE_TIME_VIEW_NAME, "horizontal_time"),
            pBold && name == PAD_CLOCK_VIEW_NAME
        ).any { it }

        val expectedTextSize = when {
            clockSizeS != 12 && name == CLOCK_VIEW_NAME -> clockSizeS.toFloat()
            // TODO：通知中心大时钟无法调整字体大小，待排查
            clockSizeB != 50 && name == BIG_TIME_VIEW_NAME -> clockSizeB.toFloat()
            clockSizeN != 12 && name in setOf(
                DATE_TIME_VIEW_NAME,
                "horizontal_time"
            ) -> clockSizeN.toFloat()
            clockSizeP != 12 && name == PAD_CLOCK_VIEW_NAME -> clockSizeP.toFloat()
            else -> -1f
        }

        val expectedAlign = if (getClockStyle != 0 && name == CLOCK_VIEW_NAME) {
            when (clockAlign) {
                1 -> View.TEXT_ALIGNMENT_CENTER
                2 -> View.TEXT_ALIGNMENT_TEXT_END
                else -> View.TEXT_ALIGNMENT_TEXT_START
            }
        } else null

        val expectedLineSpacingMult =
            if (getClockStyle != 0 && name == CLOCK_VIEW_NAME) clockTextSpacing * 0.05f else null

        val left = when (name) {
            CLOCK_VIEW_NAME -> dp2px(sClockLeftMargin.toFloat())
            BIG_TIME_VIEW_NAME -> dp2px(bClockLeftMargin.toFloat())
            PAD_CLOCK_VIEW_NAME -> dp2px(pClockLeftMargin.toFloat())
            else -> dp2px(nClockLeftMargin.toFloat())
        }
        val right = when (name) {
            CLOCK_VIEW_NAME -> dp2px(sClockRightMargin.toFloat())
            BIG_TIME_VIEW_NAME -> dp2px(bClockRightMargin.toFloat())
            PAD_CLOCK_VIEW_NAME -> dp2px(pClockRightMargin.toFloat())
            else -> dp2px(nClockRightMargin.toFloat())
        }
        val top = when (name) {
            CLOCK_VIEW_NAME -> if (sClockVerticalOffset != 12) dp2px((sClockVerticalOffset - 12) * 0.5f) else 0
            BIG_TIME_VIEW_NAME -> if (bClockVerticalOffset != 12) dp2px((bClockVerticalOffset - 12) * 0.5f) else 0
            PAD_CLOCK_VIEW_NAME -> if (pClockVerticalOffset != 12) dp2px((pClockVerticalOffset - 12) * 0.5f) else 0
            else -> if (nClockVerticalOffset != 12) dp2px((nClockVerticalOffset - 12) * 0.5f) else 0
        }
        val fixedWidthPx = if (name == CLOCK_VIEW_NAME && fixedWidth > 30) {
            (text.resources.displayMetrics.density * fixedWidth).toInt()
        } else -1

        val old = styleSnapshotMap[text]
        val newSnapshot = StyleSnapshot(
            bold = shouldUseBold,
            textSize = if (expectedTextSize > 0) expectedTextSize else text.textSize,
            textAlignment = expectedAlign ?: text.textAlignment,
            lineSpacingMult = expectedLineSpacingMult ?: 0.8f,
            paddingLeft = left,
            paddingTop = top,
            paddingRight = right,
            width = fixedWidthPx
        )

        if (old == newSnapshot) return

        if (newSnapshot.bold) text.typeface = Typeface.DEFAULT_BOLD
        if (expectedTextSize > 0) text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, expectedTextSize)
        if (expectedAlign != null) text.textAlignment = expectedAlign
        if (expectedLineSpacingMult != null) text.setLineSpacing(0f, expectedLineSpacingMult)
        text.setPaddingRelative(left, top, right, 0)
        if (fixedWidthPx > 0 && text.width != fixedWidthPx) text.width = fixedWidthPx

        styleSnapshotMap[text] = newSnapshot
    }

    private fun setMiuiClockFormat(context: Context?, name: String, textV: TextView?) {
        if (context == null || textV == null) return

        val cachedData = resolveClockData(textV) ?: return

        val baseFormat = when (name) {
            CLOCK_VIEW_NAME -> sClockName
            BIG_TIME_VIEW_NAME -> if (isSync) safeFormatB else safeFormatS
            PAD_CLOCK_VIEW_NAME -> safeFormatP
            else -> safeFormatN
        }

        val calendarObj = cachedData.calendarRef.get() ?: run {
            clockDataCache.remove(textV)
            return
        }
        val setTimeMethod = cachedData.setTimeMethod
        val formatMethod = cachedData.formatMethod

        val session = ClockFormatSession(context, textV, calendarObj, setTimeMethod, formatMethod)
        if (name == CLOCK_VIEW_NAME &&
            avoidanceController.submitClockFormat(session, formatExecutor) {
                clockDataCache.remove(textV)
            }
        ) {
            return
        }

        val localFormatSb = StringBuilder(baseFormat)
        formatExecutor.submit {
            try {
                invokeCalendarSetTime(calendarObj, setTimeMethod, System.currentTimeMillis())
                val final = invokeCalendarFormat(calendarObj, formatMethod, context, localFormatSb)
                textV.post {
                    if (!TextUtils.equals(textV.text, final)) textV.text = final
                }
            } catch (_: Throwable) {
                clockDataCache.remove(textV)
            }
        }
    }

    private fun resolveClockData(textV: TextView): CachedClockData? {
        clockDataCache[textV]?.let { return it }
        return try {
            val controller = textV.getObjectField("mMiuiStatusBarClockController")
            val calendar = controller?.getObjectField("mCalendar")
            if (controller == null || calendar == null) {
                null
            } else {
                val calClass = calendar.javaClass
                CachedClockData(
                    controllerRef = WeakReference(controller),
                    calendarRef = WeakReference(calendar),
                    calendarClass = calClass,
                    setTimeMethod = findMethodInHierarchy(calClass, "setTimeInMillis", Long::class.java),
                    formatMethod = findMethodInHierarchy(
                        calClass,
                        "format",
                        Context::class.java,
                        StringBuilder::class.java,
                        StringBuilder::class.java
                    )
                ).also { clockDataCache[textV] = it }
            }
        } catch (_: Throwable) {
            null
        }
    }

    internal fun triggerClockUpdateTime(clock: TextView) {
        val method = findUpdateTimeMethod(clock.javaClass) ?: return
        runCatching { method.invoke(clock) }
    }

    private fun findUpdateTimeMethod(cls: Class<*>): Method? {
        updateTimeMethodCache[cls]?.let { return it }
        val resolved = runCatching {
            findMethodInHierarchy(cls, UPDATE_TIME_METHOD_NAME)
        }.getOrNull() ?: return null
        resolved.isAccessible = true
        updateTimeMethodCache.putIfAbsent(cls, resolved)
        return resolved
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
                // continue to superclass
            }
            c = c.superclass
        }
        return null
    }

    internal fun findMethodInHierarchy(
        cls: Class<*>,
        name: String,
        vararg params: Class<*>
    ): Method? {
        var c: Class<*>? = cls
        while (c != null) {
            try {
                return c.getDeclaredMethod(name, *params)
            } catch (_: NoSuchMethodException) {
                // continue to superclass
            }
            c = c.superclass
        }
        return null
    }

    internal fun updateHotReloadViewState(key: String, view: TextView, add: Boolean) {
        val views = getHotReloadClockList(key)
        synchronized(views) {
            if (add) {
                if (!views.contains(view)) views.add(view)
            } else {
                views.remove(view)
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

    private fun resolveClockEntryName(clock: TextView): String? {
        if (clock.id == View.NO_ID) return null
        return runCatching { clock.resources.getResourceEntryName(clock.id) }.getOrNull()
    }

    private fun shouldTickClockName(miuiClockName: String): Boolean = when (miuiClockName) {
        CLOCK_VIEW_NAME -> ClockIslandAvoidancePolicy.hasUnquotedSeconds(sClockName)
        BIG_TIME_VIEW_NAME -> ClockIslandAvoidancePolicy.hasUnquotedSeconds(if (isSync) safeFormatB else safeFormatS)
        DATE_TIME_VIEW_NAME -> ClockIslandAvoidancePolicy.hasUnquotedSeconds(safeFormatN)
        PAD_CLOCK_VIEW_NAME -> ClockIslandAvoidancePolicy.hasUnquotedSeconds(safeFormatP)
        else -> false
    }

    private fun safeSplitFirst(str: String?): String {
        return str?.split("\n")?.firstOrNull() ?: ""
    }

    // Run on main thread inline if already on it; fall back directly if Looper isn't initialized yet.
    internal fun runOnMainThread(block: () -> Unit) {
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

    private class SecondsFrameCallback : Choreographer.FrameCallback {
        // Do NOT touch Choreographer here. `Choreographer.getInstance()` reads the current
        // thread's Looper and throws IllegalStateException("The current thread must have a
        // looper!") when there is none. `init()` runs on the LSPosed hooking thread (a plain
        // Binder thread, no Looper), so a field initializer or a postFrameCallback call at
        // construction time kills the whole StatusBarClockNew hook on hot reload. Resolve the
        // Choreographer lazily and always touch it from the main thread.
        @Volatile
        private var choreographer: Choreographer? = null

        @Volatile
        private var scheduled = false

        private val clockMap = ConcurrentHashMap<TextView, Method>()

        @Volatile
        private var active = false

        @Volatile
        private var appContext: Context? = null

        @Volatile
        private var screenReceiver: BroadcastReceiver? = null

        /**
         * Bind to the main thread's Choreographer and start the per-second tick after the
         * first clock is registered. Safe to call from any thread.
         */
        fun start() {
            runOnMainThread {
                if (clockMap.isEmpty()) return@runOnMainThread
                val target = Choreographer.getInstance()
                choreographer = target
                active = true
                if (!scheduled && isInteractive()) {
                    scheduled = true
                    target.postFrameCallback(this)
                }
            }
        }

        private fun pause() {
            runOnMainThread {
                scheduled = false
                choreographer?.removeFrameCallback(this)
            }
        }

        fun dispose() {
            val receiver = screenReceiver
            val context = appContext
            screenReceiver = null
            appContext = null
            if (receiver != null && context != null) {
                runCatching { context.unregisterReceiver(receiver) }
            }
            runOnMainThread {
                active = false
                scheduled = false
                choreographer?.removeFrameCallback(this)
            }
            clockMap.clear()
        }

        override fun doFrame(frameTimeNanos: Long) {
            // FrameCallback is delivered on the main thread, so the Looper is guaranteed here.
            val target = choreographer ?: return

            scheduled = false
            if (!canTick()) return

            for (entry in clockMap) {
                val view = entry.key
                val method = entry.value
                if (!view.isAttachedToWindow || !avoidanceController.shouldTickSeconds(view))
                    continue

                runCatching {
                    method.invoke(view)
                }
            }

            scheduleNext(target)
        }

        private fun scheduleNext(target: Choreographer) {
            if (scheduled || !canTick()) return
            scheduled = true
            target.postFrameCallbackDelayed(
                this,
                1000 - (System.currentTimeMillis() % 1000)
            )
        }

        private fun canTick(): Boolean {
            if (!active || clockMap.isEmpty()) return false
            return isInteractive()
        }

        private fun isInteractive(): Boolean {
            val pm = appContext?.getSystemService(Context.POWER_SERVICE) as? PowerManager
            return pm?.isInteractive ?: true
        }

        @Synchronized
        private fun ensureScreenTracking(context: Context) {
            val appCtx = context.applicationContext ?: context
            if (appContext == null) {
                appContext = appCtx
            }
            if (screenReceiver != null) return

            val receiver = object : BroadcastReceiver() {
                override fun onReceive(receiverContext: Context?, intent: Intent?) {
                    when (intent?.action) {
                        Intent.ACTION_SCREEN_ON -> start()
                        Intent.ACTION_SCREEN_OFF -> pause()
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            runCatching {
                appCtx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                screenReceiver = receiver
                BaseHook.registerReceiverHotReloadCleanup(appCtx, receiver)
            }
        }

        fun registerClock(textView: TextView, updateTimeMethod: Method) {
            updateTimeMethod.isAccessible = true
            if (clockMap.putIfAbsent(textView, updateTimeMethod) != null) return
            updateHotReloadViewState(STATE_CLOCK_VIEWS, textView, add = true)
            ensureScreenTracking(textView.context)
            start()
            val textViewRef = WeakReference(textView)
            val listener = object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {}

                override fun onViewDetachedFromWindow(v: View) {
                    clockMap.remove(v)
                    textViewRef.get()?.let { updateHotReloadViewState(STATE_CLOCK_VIEWS, it, add = false) }
                    v.removeOnAttachStateChangeListener(this)
                }
            }
            textView.addOnAttachStateChangeListener(listener)
            BaseHook.registerHotReloadCleanup {
                textViewRef.get()?.removeOnAttachStateChangeListener(listener)
            }
        }
    }
}
