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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.support

import android.content.Context
import android.graphics.Rect
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Choreographer
import android.view.View
import android.widget.TextView
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock.StatusBarClockNew
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px
import io.github.lingqiqi5211.ezhooktool.core.java.Constructors
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHooks
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.TimeZone
import java.util.WeakHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil

/**
 * Coordinates Super Island hooks, hot-reload view tracking, steady-state collision geometry,
 * and actual-width fallback measurement for the status bar "clock" view.
 */
internal class ClockIslandAvoidanceController(
    private val isConfigured: () -> Boolean,
    private val baseFormatProvider: () -> String
) {

    private data class ClockMeasureStyleKey(
        val textSize: Float,
        val typeface: Typeface?,
        val paddingLeft: Int,
        val paddingRight: Int,
        val letterSpacing: Float,
        val textScaleX: Float,
        val fontFeatureSettings: String?,
        val localeTag: String,
        val is24Hour: Boolean,
        val timeZoneId: String
    )

    private data class ClockMeasureCache(
        val styleKey: ClockMeasureStyleKey,
        val minuteBucket: Long,
        val lineWidthsPx: List<FloatArray>
    )

    private class ClockAvoidanceState {
        val nextSeq = AtomicLong(0L)
        val completedMeasureSeq = AtomicLong(0L)
        val appliedSeq = AtomicLong(0L)

        @Volatile
        var inFlightTargetWidth: Int = WIDTH_UNSET

        @Volatile
        var lastSubmittedTargetWidth: Int = WIDTH_UNSET

        @Volatile
        var cachedMeasure: ClockMeasureCache? = null

        @Volatile
        var selectedIndices: IntArray = IntArray(0)

        @Volatile
        var effectiveHasSeconds: Boolean? = null

        @Volatile
        var pendingHotReloadRefresh: Boolean = false

        var layoutListener: View.OnLayoutChangeListener? = null
        var attachListener: View.OnAttachStateChangeListener? = null
    }

    private val perLineFallbacks by lazy {
        ClockIslandAvoidancePolicy.buildPerLineFallbacks(baseFormatProvider())
    }

    private val clockStates: MutableMap<TextView, ClockAvoidanceState> =
        Collections.synchronizedMap(WeakHashMap())

    @Volatile
    private var hooksReady = false

    @Volatile
    private var islandControllerRef: WeakReference<Any>? = null

    @Volatile
    private var islandStateHandlerRef: WeakReference<Any>? = null

    @Volatile
    private var islandStateHandlerField: Field? = null

    @Volatile
    private var stateHandlerOuterField: Field? = null

    @Volatile
    private var islandShowingField: Field? = null

    @Volatile
    private var islandRectField: Field? = null

    @Volatile
    private var islandGetTranslationXMethod: Method? = null

    @Volatile
    private var islandSupportTranslationMethod: Method? = null

    @Volatile
    private var isFlipTinyScreenMethod: Method? = null

    @Volatile
    private var isPadConfigValue: Boolean = false

    @Volatile
    private var islandPaddingDimenId: Int? = null

    @Volatile
    private var avoidanceChoreographer: Choreographer? = null

    @Volatile
    private var avoidanceCheckScheduled = false

    private val tempClockLoc = IntArray(2)
    private val tempIslandRect = Rect()

    private val avoidanceFrameCallback = Choreographer.FrameCallback {
        avoidanceCheckScheduled = false
        evaluateAllAvoidanceClocks()
    }

    val isActive: Boolean
        get() = isConfigured() && hooksReady

    fun init() {
        BaseHook.registerHotReloadCleanup { dispose() }
        val restoredClocks = StatusBarClockNew.getHotReloadClockViews(STATE_AVOIDANCE_CLOCK_VIEWS)

        if (!isConfigured()) {
            // Clear stale runtime state and refresh any previously tracked clocks immediately
            // so trimmed text does not stick until the next minute tick.
            BaseHook.putHotReloadRuntimeState(STATE_AVOIDANCE_CLOCK_VIEWS, null)
            BaseHook.putHotReloadRuntimeState(STATE_ISLAND_CONTROLLER, null)
            for (clock in restoredClocks) {
                StatusBarClockNew.runOnMainThread { StatusBarClockNew.triggerClockUpdateTime(clock) }
            }
            return
        }

        installIslandAvoidanceHooks()
        if (!isActive) return

        for (clock in restoredClocks) {
            registerClockIfNeeded(clock, forceRefreshAfterRestore = true)
        }
    }

    fun registerClockIfNeeded(clock: TextView, forceRefreshAfterRestore: Boolean = false) {
        if (!isActive) return
        val state: ClockAvoidanceState?
        synchronized(clockStates) {
            if (clockStates.containsKey(clock)) {
                state = null
            } else {
                state = ClockAvoidanceState().apply {
                    pendingHotReloadRefresh = forceRefreshAfterRestore
                }
                clockStates[clock] = state
            }
        }
        if (state == null) return

        StatusBarClockNew.updateHotReloadViewState(STATE_AVOIDANCE_CLOCK_VIEWS, clock, add = true)

        val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            scheduleAvoidanceCheck()
        }
        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                scheduleAvoidanceCheck()
            }

            override fun onViewDetachedFromWindow(v: View) {
                val target = v as? TextView ?: return
                synchronized(clockStates) { clockStates.remove(target) }
                StatusBarClockNew.updateHotReloadViewState(
                    STATE_AVOIDANCE_CLOCK_VIEWS,
                    target,
                    add = false
                )
                target.removeOnLayoutChangeListener(layoutListener)
                target.removeOnAttachStateChangeListener(this)
            }
        }
        state.layoutListener = layoutListener
        state.attachListener = attachListener
        clock.addOnLayoutChangeListener(layoutListener)
        clock.addOnAttachStateChangeListener(attachListener)

        if (clock.isAttachedToWindow && clock.isLaidOut) {
            scheduleAvoidanceCheck()
        }
    }

    fun shouldTickSeconds(view: TextView): Boolean {
        if (!isActive) return true
        return synchronized(clockStates) { clockStates[view]?.effectiveHasSeconds } ?: true
    }

    fun submitClockFormat(
        context: Context,
        textV: TextView,
        calendarObj: Any,
        setTimeMethod: Method?,
        formatMethod: Method?,
        formatExecutor: ExecutorService,
        onError: () -> Unit
    ): Boolean {
        if (!isActive || perLineFallbacks.isEmpty()) return false

        registerClockIfNeeded(textV)
        val state = synchronized(clockStates) { clockStates[textV] } ?: return false
        state.pendingHotReloadRefresh = false
        val availableWidthPx = computeAvailableWidthForClock(textV)
        val targetWidthKey = availableWidthPx ?: WIDTH_NONE
        val requestSeq = state.nextSeq.incrementAndGet()
        state.inFlightTargetWidth = targetWidthKey
        state.lastSubmittedTargetWidth = targetWidthKey

        val baseFormat = baseFormatProvider()
        val baseHasSeconds = ClockIslandAvoidancePolicy.hasUnquotedSeconds(baseFormat)
        val styleKey: ClockMeasureStyleKey?
        val horizontalPaddingPx: Int
        val hysteresisPx: Float
        val paintSnapshot: TextPaint?
        if (availableWidthPx != null) {
            val paddingLeft = textV.paddingLeft
            val paddingRight = textV.paddingRight
            horizontalPaddingPx = paddingLeft + paddingRight
            styleKey = ClockMeasureStyleKey(
                textSize = textV.textSize,
                typeface = textV.typeface,
                paddingLeft = paddingLeft,
                paddingRight = paddingRight,
                letterSpacing = textV.paint.letterSpacing,
                textScaleX = textV.paint.textScaleX,
                fontFeatureSettings = textV.paint.fontFeatureSettings,
                localeTag = textV.textLocale.toLanguageTag(),
                is24Hour = DateFormat.is24HourFormat(context),
                timeZoneId = TimeZone.getDefault().id
            )
            hysteresisPx = textV.resources.displayMetrics.density * ISLAND_HYSTERESIS_DP
            paintSnapshot = TextPaint(textV.paint)
        } else {
            horizontalPaddingPx = 0
            styleKey = null
            hysteresisPx = 0f
            paintSnapshot = null
        }

        formatExecutor.submit {
            try {
                val now = System.currentTimeMillis()
                val minuteBucket = now / MILLIS_PER_MINUTE
                val final = if (availableWidthPx == null || styleKey == null || paintSnapshot == null) {
                    StatusBarClockNew.invokeCalendarSetTime(calendarObj, setTimeMethod, now)
                    state.cachedMeasure = null
                    state.selectedIndices = IntArray(0)
                    state.effectiveHasSeconds = null
                    completeWorkerStep(state, requestSeq)
                    StatusBarClockNew.invokeCalendarFormat(
                        calendarObj,
                        formatMethod,
                        context,
                        StringBuilder(baseFormat)
                    )
                } else {
                    val existing = state.cachedMeasure
                    var calendarAtNow = false
                    val measured = if (existing != null &&
                        existing.styleKey == styleKey &&
                        existing.minuteBucket == minuteBucket
                    ) {
                        existing
                    } else {
                        // Measure candidate widths at most once per minute (using worst-case :58
                        // when seconds are enabled) so ticking seconds neither re-measures every
                        // second nor flickers around marginal digit widths like :11 vs :58.
                        val measureMillis = if (baseHasSeconds) {
                            minuteBucket * MILLIS_PER_MINUTE + WORST_CASE_SECOND_OFFSET_MS
                        } else {
                            calendarAtNow = true
                            now
                        }
                        StatusBarClockNew.invokeCalendarSetTime(calendarObj, setTimeMethod, measureMillis)
                        measureAllCandidateLines(
                            calendarObj = calendarObj,
                            formatMethod = formatMethod,
                            context = context,
                            paint = paintSnapshot,
                            horizontalPaddingPx = horizontalPaddingPx,
                            styleKey = styleKey,
                            minuteBucket = minuteBucket
                        ).also { state.cachedMeasure = it }
                    }
                    val nextIndices = resolveSelectedIndices(
                        measured,
                        state.selectedIndices,
                        availableWidthPx,
                        hysteresisPx
                    )
                    val targetFormat = buildEffectiveFormat(nextIndices)
                    state.selectedIndices = nextIndices
                    state.effectiveHasSeconds = ClockIslandAvoidancePolicy.hasUnquotedSeconds(targetFormat)
                    completeWorkerStep(state, requestSeq)
                    if (!calendarAtNow) {
                        StatusBarClockNew.invokeCalendarSetTime(calendarObj, setTimeMethod, now)
                    }
                    StatusBarClockNew.invokeCalendarFormat(
                        calendarObj,
                        formatMethod,
                        context,
                        StringBuilder(targetFormat)
                    )
                }
                textV.post {
                    if (requestSeq >= state.appliedSeq.get()) {
                        state.appliedSeq.set(requestSeq)
                        if (!TextUtils.equals(textV.text, final)) {
                            textV.text = final
                        }
                    }
                }
            } catch (_: Throwable) {
                if (state.nextSeq.get() == requestSeq) {
                    state.inFlightTargetWidth = WIDTH_UNSET
                }
                onError()
            }
        }
        return true
    }

    private fun completeWorkerStep(state: ClockAvoidanceState, requestSeq: Long) {
        state.completedMeasureSeq.set(requestSeq)
        if (state.nextSeq.get() == requestSeq) {
            state.inFlightTargetWidth = WIDTH_UNSET
        }
    }

    private fun installIslandAvoidanceHooks() {
        runCatching {
            val controllerClass =
                BaseHook.findClassIfExists("com.android.systemui.statusbar.StatusBarIslandControllerImpl")
            val stateHandlerClass = BaseHook.findClassIfExists(
                "com.android.systemui.statusbar.StatusBarIslandControllerImpl\$IslandStateHandler"
            )
            if (controllerClass == null || stateHandlerClass == null) {
                XposedLog.w(
                    StatusBarClockNew.TAG,
                    StatusBarClockNew.getPackageName().orEmpty(),
                    "Skip clock island avoidance: StatusBarIslandControllerImpl unavailable"
                )
                return
            }

            val updateMethod = StatusBarClockNew.findMethodInHierarchy(
                stateHandlerClass,
                "islandUpdate",
                Boolean::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!
            )
            val stateField = StatusBarClockNew.findFieldInHierarchy(controllerClass, "islandStateHandler")
            val showingField = StatusBarClockNew.findFieldInHierarchy(stateHandlerClass, "islandShowing")
            val rectField = StatusBarClockNew.findFieldInHierarchy(stateHandlerClass, "islandRect")

            if (updateMethod == null || stateField == null || showingField == null || rectField == null) {
                XposedLog.w(
                    StatusBarClockNew.TAG,
                    StatusBarClockNew.getPackageName().orEmpty(),
                    "Skip clock island avoidance: required island fields or islandUpdate missing"
                )
                return
            }

            stateField.isAccessible = true
            showingField.isAccessible = true
            rectField.isAccessible = true

            islandStateHandlerField = stateField
            islandShowingField = showingField
            islandRectField = rectField
            stateHandlerOuterField =
                StatusBarClockNew.findFieldInHierarchy(stateHandlerClass, "this\$0")?.apply {
                    isAccessible = true
                }
            islandGetTranslationXMethod =
                StatusBarClockNew.findMethodInHierarchy(controllerClass, "getTranslationX")?.apply {
                    isAccessible = true
                }
            islandSupportTranslationMethod =
                StatusBarClockNew.findMethodInHierarchy(
                    controllerClass,
                    "supportIslandTranslation",
                    Int::class.javaPrimitiveType!!
                )?.apply { isAccessible = true }

            val miuiConfigsClass = BaseHook.findClassIfExists("com.miui.utils.configs.MiuiConfigs")
            isFlipTinyScreenMethod = miuiConfigsClass?.let {
                StatusBarClockNew.findMethodInHierarchy(it, "isFlipTinyScreen", Context::class.java)
            }?.apply { isAccessible = true }
            isPadConfigValue = miuiConfigsClass?.let {
                StatusBarClockNew.findFieldInHierarchy(it, "IS_PAD")
            }?.apply { isAccessible = true }?.let {
                runCatching { it.getBoolean(null) }.getOrDefault(false)
            } ?: false

            // Prevent ART from keeping islandUpdate inlined inside StatusBarIslandControllerImpl$handler$1.
            BaseHook.findClassIfExists("com.android.systemui.statusbar.StatusBarIslandControllerImpl\$handler\$1")
                ?.let { BaseHook.deoptimizeMethods(it, "handleMessage") }

            BaseHook.getHotReloadRuntimeState(STATE_ISLAND_CONTROLLER, Any::class.java)?.let {
                captureIslandController(it)
            }

            Constructors.find(controllerClass).toList().createAfterHooks { param ->
                captureIslandController(param.thisObject)
            }

            controllerClass.declaredMethods
                .firstOrNull { method ->
                    method.name == "addOnIslandStatusChangedListener" && method.parameterCount == 1
                }
                ?.createAfterHook { param ->
                    captureIslandController(param.thisObject)
                    scheduleAvoidanceCheck()
                }

            updateMethod.createAfterHook { param ->
                captureIslandStateHandler(param.thisObject)
                scheduleAvoidanceCheck()
            }

            hooksReady = true
        }.onFailure {
            hooksReady = false
            XposedLog.w(
                StatusBarClockNew.TAG,
                StatusBarClockNew.getPackageName().orEmpty(),
                "Skip clock island avoidance: hook setup failed",
                it
            )
        }
    }

    private fun captureIslandController(controller: Any?) {
        if (controller == null) return
        if (islandControllerRef?.get() !== controller) {
            islandControllerRef = WeakReference(controller)
            BaseHook.putHotReloadRuntimeState(STATE_ISLAND_CONTROLLER, controller)
        }
        val stateHandler = runCatching { islandStateHandlerField?.get(controller) }.getOrNull()
        if (stateHandler != null && islandStateHandlerRef?.get() !== stateHandler) {
            islandStateHandlerRef = WeakReference(stateHandler)
        }
    }

    private fun captureIslandStateHandler(stateHandler: Any?) {
        if (stateHandler == null) return
        if (islandStateHandlerRef?.get() !== stateHandler) {
            islandStateHandlerRef = WeakReference(stateHandler)
        }
        if (islandControllerRef?.get() == null) {
            val outer = runCatching { stateHandlerOuterField?.get(stateHandler) }.getOrNull()
            if (outer != null) {
                islandControllerRef = WeakReference(outer)
                BaseHook.putHotReloadRuntimeState(STATE_ISLAND_CONTROLLER, outer)
            }
        }
    }

    private fun scheduleAvoidanceCheck() {
        if (!isActive) return
        StatusBarClockNew.runOnMainThread {
            if (!isActive || avoidanceCheckScheduled) return@runOnMainThread
            val target = avoidanceChoreographer ?: Choreographer.getInstance().also {
                avoidanceChoreographer = it
            }
            avoidanceCheckScheduled = true
            target.postFrameCallback(avoidanceFrameCallback)
        }
    }

    private fun dispose() {
        hooksReady = false
        StatusBarClockNew.runOnMainThread {
            avoidanceCheckScheduled = false
            avoidanceChoreographer?.removeFrameCallback(avoidanceFrameCallback)
        }
        val entries = synchronized(clockStates) {
            clockStates.entries.map { it.key to it.value }.also { clockStates.clear() }
        }
        for ((clock, state) in entries) {
            state.layoutListener?.let { clock.removeOnLayoutChangeListener(it) }
            state.attachListener?.let { clock.removeOnAttachStateChangeListener(it) }
        }
    }

    private fun evaluateAllAvoidanceClocks() {
        if (!isActive) return
        val clocks = synchronized(clockStates) { clockStates.keys.toList() }
        for (clock in clocks) {
            runCatching { evaluateAvoidanceForClock(clock) }
        }
    }

    private fun evaluateAvoidanceForClock(clock: TextView) {
        if (!clock.isAttachedToWindow || !clock.isLaidOut) return
        val state = synchronized(clockStates) { clockStates[clock] } ?: return
        val availableWidthPx = computeAvailableWidthForClock(clock)
        val targetWidthKey = availableWidthPx ?: WIDTH_NONE

        if (state.nextSeq.get() > state.completedMeasureSeq.get() &&
            state.inFlightTargetWidth == targetWidthKey
        ) {
            return
        }
        if (state.pendingHotReloadRefresh) {
            state.pendingHotReloadRefresh = false
            StatusBarClockNew.triggerClockUpdateTime(clock)
            return
        }
        if (availableWidthPx == null) {
            if (state.selectedIndices.any { it != 0 } || state.lastSubmittedTargetWidth >= 0) {
                StatusBarClockNew.triggerClockUpdateTime(clock)
            }
            return
        }

        val measure = state.cachedMeasure
        if (measure == null) {
            StatusBarClockNew.triggerClockUpdateTime(clock)
            return
        }

        val hysteresisPx = clock.resources.displayMetrics.density * ISLAND_HYSTERESIS_DP
        val nextIndices = resolveSelectedIndices(
            measure,
            state.selectedIndices,
            availableWidthPx,
            hysteresisPx
        )
        if (!nextIndices.contentEquals(state.selectedIndices)) {
            StatusBarClockNew.triggerClockUpdateTime(clock)
        }
    }

    private fun computeAvailableWidthForClock(clock: TextView): Int? {
        val stateHandler = islandStateHandlerRef?.get() ?: return null
        val isShowing = runCatching { islandShowingField?.getBoolean(stateHandler) == true }
            .getOrDefault(false)
        if (!isShowing) return null

        val rawRect = runCatching { islandRectField?.get(stateHandler) as? Rect }.getOrNull()
            ?: return null
        if (rawRect.isEmpty) return null
        tempIslandRect.set(rawRect)

        if (!clock.isAttachedToWindow || !clock.isLaidOut || clock.visibility != View.VISIBLE ||
            !clock.isShown || clock.height <= 0
        ) {
            return null
        }

        val tinyScreenMethod = isFlipTinyScreenMethod
        if (tinyScreenMethod != null) {
            val tiny = runCatching { tinyScreenMethod.invoke(null, clock.context) == true }
                .getOrDefault(false)
            if (tiny) return null
        }

        getLocationInWindowWithoutTransform(clock, tempClockLoc)
        if (tempClockLoc[0] < 0 || tempClockLoc[1] < 0) return null

        if (!ClockIslandAvoidancePolicy.rectsVerticallyOverlap(
                clockTopPx = tempClockLoc[1],
                clockBottomPx = tempClockLoc[1] + clock.height,
                islandTopPx = tempIslandRect.top,
                islandBottomPx = tempIslandRect.bottom
            )
        ) {
            return null
        }

        // IslandStretchAnimation skips translating `leftContainer` when MiuiConfigs.IS_PAD is true.
        val controller = islandControllerRef?.get()
        val tx = if (!isPadConfigValue && controller != null && supportsIslandTranslation(controller)) {
            getControllerTranslationX(controller)
        } else {
            0f
        }
        return ClockIslandAvoidancePolicy.computeAvailableWidthPx(
            isRtl = clock.layoutDirection == View.LAYOUT_DIRECTION_RTL,
            clockLeftPx = tempClockLoc[0],
            clockWidthPx = clock.width,
            translationX = tx,
            islandLeftPx = tempIslandRect.left,
            islandRightPx = tempIslandRect.right,
            paddingPx = resolveIslandPaddingPx(clock)
        )
    }

    private fun getLocationInWindowWithoutTransform(view: View, out: IntArray) {
        var x = view.left
        var y = view.top
        var parent = view.parent
        while (parent is View) {
            x += parent.left - parent.scrollX
            y += parent.top - parent.scrollY
            parent = parent.parent
        }
        out[0] = x
        out[1] = y
    }

    private fun supportsIslandTranslation(controller: Any): Boolean {
        val m = islandSupportTranslationMethod ?: return false
        return runCatching { m.invoke(controller, 0) == true }.getOrDefault(false)
    }

    private fun getControllerTranslationX(controller: Any): Float {
        val m = islandGetTranslationXMethod ?: return 0f
        return runCatching { (m.invoke(controller) as? Number)?.toFloat() ?: 0f }.getOrDefault(0f)
    }

    private fun resolveIslandPaddingPx(clock: TextView): Int {
        val res = clock.resources
        val cachedId = islandPaddingDimenId ?: res.getIdentifier(
            "status_bar_island_padding",
            "dimen",
            "com.android.systemui"
        ).also { islandPaddingDimenId = it }
        if (cachedId != 0) {
            val dimenPx = runCatching { res.getDimensionPixelSize(cachedId) }.getOrNull()
            if (dimenPx != null && dimenPx >= 0) return dimenPx
        }
        return dp2px(ISLAND_PADDING_FALLBACK_DP)
    }

    private fun measureAllCandidateLines(
        calendarObj: Any,
        formatMethod: Method?,
        context: Context,
        paint: TextPaint,
        horizontalPaddingPx: Int,
        styleKey: ClockMeasureStyleKey,
        minuteBucket: Long
    ): ClockMeasureCache {
        val widths = perLineFallbacks.map { candidates ->
            FloatArray(candidates.size) { idx ->
                val formatted = StatusBarClockNew.invokeCalendarFormat(
                    calendarObj,
                    formatMethod,
                    context,
                    StringBuilder(candidates[idx])
                )
                ceil(paint.measureText(formatted).toDouble()).toFloat() + horizontalPaddingPx
            }
        }
        return ClockMeasureCache(styleKey, minuteBucket, widths)
    }

    private fun resolveSelectedIndices(
        measure: ClockMeasureCache,
        current: IntArray,
        availableWidthPx: Int?,
        hysteresisPx: Float
    ): IntArray = IntArray(measure.lineWidthsPx.size) { i ->
        val prev = if (i < current.size) current[i] else 0
        ClockIslandAvoidancePolicy.selectBestLevel(
            candidateWidthsPx = measure.lineWidthsPx[i],
            currentIdx = prev,
            availableWidthPx = availableWidthPx,
            hysteresisPx = hysteresisPx
        )
    }

    private fun buildEffectiveFormat(indices: IntArray): String {
        val baseFormat = baseFormatProvider()
        if (perLineFallbacks.isEmpty()) return baseFormat
        if (perLineFallbacks.size == 1) {
            val candidates = perLineFallbacks[0]
            val idx = if (indices.isNotEmpty()) indices[0].coerceIn(0, candidates.lastIndex) else 0
            return candidates[idx]
        }
        val sb = StringBuilder(baseFormat.length)
        for (i in perLineFallbacks.indices) {
            if (i > 0) sb.append('\n')
            val candidates = perLineFallbacks[i]
            val idx = if (i < indices.size) indices[i].coerceIn(0, candidates.lastIndex) else 0
            sb.append(candidates[idx])
        }
        return sb.toString()
    }

    companion object {
        private const val STATE_AVOIDANCE_CLOCK_VIEWS = "StatusBarClockNew.avoidanceClockViews"
        private const val STATE_ISLAND_CONTROLLER = "StatusBarClockNew.islandController"
        private const val WIDTH_NONE = -1
        private const val WIDTH_UNSET = -2
        private const val MILLIS_PER_MINUTE = 60_000L
        private const val WORST_CASE_SECOND_OFFSET_MS = 58_000L
        private const val ISLAND_HYSTERESIS_DP = 2f
        private const val ISLAND_PADDING_FALLBACK_DP = 4f
    }
}
