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

internal data class ClockFormatSession(
    val context: Context,
    val view: TextView,
    val calendarObj: Any,
    val setTimeMethod: Method?,
    val formatMethod: Method?
)

private data class PaintStyleKey(
    val textSize: Float,
    val typeface: Typeface?,
    val letterSpacing: Float,
    val textScaleX: Float,
    val fontFeatureSettings: String?
)

private data class EnvironmentStyleKey(
    val paddingLeft: Int,
    val paddingRight: Int,
    val localeTag: String,
    val is24Hour: Boolean,
    val timeZoneId: String
)

private data class ClockMeasureStyleKey(
    val paintStyle: PaintStyleKey,
    val env: EnvironmentStyleKey
)

private data class ClockMeasureCache(
    val styleKey: ClockMeasureStyleKey,
    val minuteBucket: Long,
    val lineWidthsPx: List<FloatArray>
)

private data class IslandReflectors(
    val updateMethod: Method,
    val stateField: Field,
    val stateOuterField: Field?,
    val showingField: Field,
    val rectField: Field
)

private data class IslandOptionalReflectors(
    val getTranslationXMethod: Method?,
    val supportTranslationMethod: Method?,
    val isFlipTinyScreenMethod: Method?,
    val isPadConfigValue: Boolean
)

private data class ResolvedIslandHooks(
    val required: IslandReflectors,
    val optional: IslandOptionalReflectors
)

private data class PendingFormatRequest(
    val session: ClockFormatSession,
    val state: ClockAvoidanceState,
    val availableWidthPx: Int?,
    val styleKey: ClockMeasureStyleKey?,
    val paint: TextPaint?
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

private const val STATE_AVOIDANCE_CLOCK_VIEWS = "StatusBarClockNew.avoidanceClockViews"
private const val STATE_ISLAND_CONTROLLER = "StatusBarClockNew.islandController"
private const val WIDTH_NONE = -1
private const val WIDTH_UNSET = -2
private const val MILLIS_PER_MINUTE = 60_000L
private const val WORST_CASE_SECOND_OFFSET_MS = 58_000L
private const val ISLAND_HYSTERESIS_DP = 2f
private const val ISLAND_PADDING_FALLBACK_DP = 4f

private class IslandHookRegistrar(
    private val onResolved: (ResolvedIslandHooks) -> Unit,
    private val onController: (Any?) -> Unit,
    private val onStateHandler: (Any?) -> Unit,
    private val onIslandEvent: () -> Unit
) {

    fun install(): Boolean = runCatching {
        val controllerClass =
            BaseHook.findClassIfExists("com.android.systemui.statusbar.StatusBarIslandControllerImpl")
        val stateHandlerClass = BaseHook.findClassIfExists(
            "com.android.systemui.statusbar.StatusBarIslandControllerImpl\$IslandStateHandler"
        )
        if (controllerClass == null || stateHandlerClass == null) {
            warn("Skip clock island avoidance: StatusBarIslandControllerImpl unavailable")
            return false
        }
        val required = resolveRequiredReflectors(controllerClass, stateHandlerClass)
        if (required == null) {
            warn("Skip clock island avoidance: required island fields or islandUpdate missing")
            return false
        }
        onResolved(ResolvedIslandHooks(required, resolveOptionalReflectors(controllerClass)))
        attachHooks(controllerClass, required.updateMethod)
        true
    }.getOrElse { err ->
        warn("Skip clock island avoidance: hook setup failed", err)
        false
    }

    private fun resolveRequiredReflectors(
        controllerClass: Class<*>,
        stateHandlerClass: Class<*>
    ): IslandReflectors? {
        val updateMethod = StatusBarClockNew.findMethodInHierarchy(
            stateHandlerClass,
            "islandUpdate",
            Boolean::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!
        ) ?: return null
        val stateField = StatusBarClockNew.findFieldInHierarchy(controllerClass, "islandStateHandler")
            ?.apply { isAccessible = true } ?: return null
        val showingField = StatusBarClockNew.findFieldInHierarchy(stateHandlerClass, "islandShowing")
            ?.apply { isAccessible = true } ?: return null
        val rectField = StatusBarClockNew.findFieldInHierarchy(stateHandlerClass, "islandRect")
            ?.apply { isAccessible = true } ?: return null
        val stateOuterField = StatusBarClockNew.findFieldInHierarchy(stateHandlerClass, "this\$0")
            ?.apply { isAccessible = true }
        return IslandReflectors(updateMethod, stateField, stateOuterField, showingField, rectField)
    }

    private fun resolveOptionalReflectors(controllerClass: Class<*>): IslandOptionalReflectors {
        val getTx = StatusBarClockNew.findMethodInHierarchy(controllerClass, "getTranslationX")
            ?.apply { isAccessible = true }
        val supportTx = StatusBarClockNew.findMethodInHierarchy(
            controllerClass,
            "supportIslandTranslation",
            Int::class.javaPrimitiveType!!
        )?.apply { isAccessible = true }

        val miuiConfigsClass = BaseHook.findClassIfExists("com.miui.utils.configs.MiuiConfigs")
        val flipTiny = miuiConfigsClass?.let {
            StatusBarClockNew.findMethodInHierarchy(it, "isFlipTinyScreen", Context::class.java)
        }?.apply { isAccessible = true }
        val isPad = miuiConfigsClass?.let {
            StatusBarClockNew.findFieldInHierarchy(it, "IS_PAD")
        }?.apply { isAccessible = true }?.let {
            runCatching { it.getBoolean(null) }.getOrDefault(false)
        } ?: false
        return IslandOptionalReflectors(getTx, supportTx, flipTiny, isPad)
    }

    private fun attachHooks(controllerClass: Class<*>, updateMethod: Method) {
        // Prevent ART from keeping islandUpdate inlined inside StatusBarIslandControllerImpl$handler$1.
        BaseHook.findClassIfExists("com.android.systemui.statusbar.StatusBarIslandControllerImpl\$handler\$1")
            ?.let { BaseHook.deoptimizeMethods(it, "handleMessage") }

        BaseHook.getHotReloadRuntimeState(STATE_ISLAND_CONTROLLER, Any::class.java)?.let {
            onController(it)
        }
        Constructors.find(controllerClass).toList().createAfterHooks { param ->
            onController(param.thisObject)
        }
        controllerClass.declaredMethods
            .firstOrNull { it.name == "addOnIslandStatusChangedListener" && it.parameterCount == 1 }
            ?.createAfterHook { param ->
                onController(param.thisObject)
                onIslandEvent()
            }
        updateMethod.createAfterHook { param ->
            onStateHandler(param.thisObject)
            onIslandEvent()
        }
    }

    private fun warn(message: String, error: Throwable? = null) {
        val pkg = StatusBarClockNew.getPackageName().orEmpty()
        if (error != null) {
            XposedLog.w(StatusBarClockNew.TAG, pkg, message, error)
        } else {
            XposedLog.w(StatusBarClockNew.TAG, pkg, message)
        }
    }
}

private class IslandHostBridge(private val onIslandEvent: () -> Unit) {
    @Volatile
    private var islandControllerRef: WeakReference<Any>? = null

    @Volatile
    private var islandStateHandlerRef: WeakReference<Any>? = null

    @Volatile
    private var reflectors: IslandReflectors? = null

    @Volatile
    private var optionalReflectors: IslandOptionalReflectors? = null

    @Volatile
    private var islandPaddingDimenId: Int? = null

    private val tempClockLoc = IntArray(2)
    private val tempIslandRect = Rect()

    fun install(): Boolean = IslandHookRegistrar(
        onResolved = { bundle ->
            reflectors = bundle.required
            optionalReflectors = bundle.optional
        },
        onController = { captureController(it) },
        onStateHandler = { captureStateHandler(it) },
        onIslandEvent = onIslandEvent
    ).install()

    private fun captureController(controller: Any?) {
        if (controller == null) return
        if (islandControllerRef?.get() !== controller) {
            islandControllerRef = WeakReference(controller)
            BaseHook.putHotReloadRuntimeState(STATE_ISLAND_CONTROLLER, controller)
        }
        val stateHandler = runCatching { reflectors?.stateField?.get(controller) }.getOrNull()
        if (stateHandler != null && islandStateHandlerRef?.get() !== stateHandler) {
            islandStateHandlerRef = WeakReference(stateHandler)
        }
    }

    private fun captureStateHandler(stateHandler: Any?) {
        if (stateHandler == null) return
        if (islandStateHandlerRef?.get() !== stateHandler) {
            islandStateHandlerRef = WeakReference(stateHandler)
        }
        if (islandControllerRef?.get() == null) {
            val outer = runCatching { reflectors?.stateOuterField?.get(stateHandler) }.getOrNull()
            if (outer != null) {
                islandControllerRef = WeakReference(outer)
                BaseHook.putHotReloadRuntimeState(STATE_ISLAND_CONTROLLER, outer)
            }
        }
    }

    fun computeAvailableWidth(clock: TextView): Int? {
        val activeReflectors = reflectors ?: return null
        val stateHandler = islandStateHandlerRef?.get() ?: return null
        val isShowing = runCatching { activeReflectors.showingField.getBoolean(stateHandler) }
            .getOrDefault(false)
        val rawRect = if (isShowing) {
            runCatching { activeReflectors.rectField.get(stateHandler) as? Rect }.getOrNull()
        } else null
        if (rawRect == null || rawRect.isEmpty || !isClockEligible(clock)) return null

        tempIslandRect.set(rawRect)
        getLocationWithoutTransform(clock, tempClockLoc)
        val hasValidPos = tempClockLoc[0] >= 0 && tempClockLoc[1] >= 0
        if (!hasValidPos) return null

        val overlaps = ClockIslandAvoidancePolicy.rectsVerticallyOverlap(
            clockTopPx = tempClockLoc[1],
            clockBottomPx = tempClockLoc[1] + clock.height,
            islandTopPx = tempIslandRect.top,
            islandBottomPx = tempIslandRect.bottom
        )
        if (!overlaps) return null

        val clockBounds = ClockAnchorBounds(
            isRtl = clock.layoutDirection == View.LAYOUT_DIRECTION_RTL,
            leftPx = tempClockLoc[0],
            widthPx = clock.width,
            translationX = resolveTranslationX()
        )
        val islandBounds = IslandHorizontalBounds(
            leftPx = tempIslandRect.left,
            rightPx = tempIslandRect.right,
            paddingPx = resolveIslandPaddingPx(clock)
        )
        return ClockIslandAvoidancePolicy.computeAvailableWidthPx(clockBounds, islandBounds)
    }

    private fun isClockEligible(clock: TextView): Boolean {
        if (!clock.isAttachedToWindow || !clock.isLaidOut) return false
        if (!clock.isShown || clock.height <= 0) return false
        val tinyScreenMethod = optionalReflectors?.isFlipTinyScreenMethod ?: return true
        val isTiny = runCatching { tinyScreenMethod.invoke(null, clock.context) == true }
            .getOrDefault(false)
        return !isTiny
    }

    private fun getLocationWithoutTransform(view: View, out: IntArray) {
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

    private fun resolveTranslationX(): Float {
        val optional = optionalReflectors ?: return 0f
        // IslandStretchAnimation skips translating `leftContainer` when MiuiConfigs.IS_PAD is true.
        if (optional.isPadConfigValue) return 0f
        val controller = islandControllerRef?.get() ?: return 0f
        val supportMethod = optional.supportTranslationMethod ?: return 0f
        val supported = runCatching { supportMethod.invoke(controller, 0) == true }
            .getOrDefault(false)
        if (!supported) return 0f
        val getTxMethod = optional.getTranslationXMethod ?: return 0f
        return runCatching { (getTxMethod.invoke(controller) as? Number)?.toFloat() ?: 0f }
            .getOrDefault(0f)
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
}

private class AvoidanceMeasureWorker(
    private val perLineFallbacks: List<List<String>>,
    private val baseFormatProvider: () -> String
) {

    fun executeFormatJob(
        request: PendingFormatRequest,
        requestSeq: Long,
        onError: () -> Unit
    ) {
        val session = request.session
        val state = request.state
        try {
            val final = computeFormattedText(request, requestSeq)
            session.view.post { applyFormattedText(session.view, state, requestSeq, final) }
        } catch (_: Throwable) {
            if (state.nextSeq.get() == requestSeq) {
                state.inFlightTargetWidth = WIDTH_UNSET
            }
            onError()
        }
    }

    private fun applyFormattedText(
        view: TextView,
        state: ClockAvoidanceState,
        requestSeq: Long,
        final: String
    ) {
        if (requestSeq < state.appliedSeq.get()) return
        state.appliedSeq.set(requestSeq)
        if (!TextUtils.equals(view.text, final)) {
            view.text = final
        }
    }

    private fun computeFormattedText(request: PendingFormatRequest, requestSeq: Long): String {
        val session = request.session
        val state = request.state
        val now = System.currentTimeMillis()
        val availableWidthPx = request.availableWidthPx
        val styleKey = request.styleKey
        val paint = request.paint
        val baseFormat = baseFormatProvider()

        if (availableWidthPx == null || styleKey == null || paint == null) {
            return formatWithoutAvoidance(session, state, requestSeq, now, baseFormat)
        }

        val (measured, calendarAtNow) = obtainMeasuredCache(
            request = request,
            paint = paint,
            styleKey = styleKey,
            now = now,
            baseFormat = baseFormat
        )
        val hysteresisPx = session.view.resources.displayMetrics.density * ISLAND_HYSTERESIS_DP
        val nextIndices = resolveSelectedIndices(measured, state.selectedIndices, availableWidthPx, hysteresisPx)
        val targetFormat = buildEffectiveFormat(nextIndices)
        state.selectedIndices = nextIndices
        state.effectiveHasSeconds = ClockIslandAvoidancePolicy.hasUnquotedSeconds(targetFormat)
        markWorkerDone(state, requestSeq)

        if (!calendarAtNow) {
            StatusBarClockNew.invokeCalendarSetTime(session.calendarObj, session.setTimeMethod, now)
        }
        return StatusBarClockNew.invokeCalendarFormat(
            session.calendarObj,
            session.formatMethod,
            session.context,
            StringBuilder(targetFormat)
        )
    }

    private fun formatWithoutAvoidance(
        session: ClockFormatSession,
        state: ClockAvoidanceState,
        requestSeq: Long,
        now: Long,
        baseFormat: String
    ): String {
        StatusBarClockNew.invokeCalendarSetTime(session.calendarObj, session.setTimeMethod, now)
        state.cachedMeasure = null
        state.selectedIndices = IntArray(0)
        state.effectiveHasSeconds = null
        markWorkerDone(state, requestSeq)
        return StatusBarClockNew.invokeCalendarFormat(
            session.calendarObj,
            session.formatMethod,
            session.context,
            StringBuilder(baseFormat)
        )
    }

    private fun obtainMeasuredCache(
        request: PendingFormatRequest,
        paint: TextPaint,
        styleKey: ClockMeasureStyleKey,
        now: Long,
        baseFormat: String
    ): Pair<ClockMeasureCache, Boolean> {
        val session = request.session
        val state = request.state
        val minuteBucket = now / MILLIS_PER_MINUTE
        val existing = state.cachedMeasure
        if (existing != null && existing.styleKey == styleKey && existing.minuteBucket == minuteBucket) {
            return existing to false
        }
        val baseHasSeconds = ClockIslandAvoidancePolicy.hasUnquotedSeconds(baseFormat)
        val calendarAtNow = !baseHasSeconds
        val measureMillis = if (baseHasSeconds) {
            minuteBucket * MILLIS_PER_MINUTE + WORST_CASE_SECOND_OFFSET_MS
        } else {
            now
        }
        StatusBarClockNew.invokeCalendarSetTime(session.calendarObj, session.setTimeMethod, measureMillis)
        val fresh = measureAllCandidateLines(session, paint, styleKey, minuteBucket)
        state.cachedMeasure = fresh
        return fresh to calendarAtNow
    }

    private fun markWorkerDone(state: ClockAvoidanceState, requestSeq: Long) {
        state.completedMeasureSeq.set(requestSeq)
        if (state.nextSeq.get() == requestSeq) {
            state.inFlightTargetWidth = WIDTH_UNSET
        }
    }

    private fun measureAllCandidateLines(
        session: ClockFormatSession,
        paint: TextPaint,
        styleKey: ClockMeasureStyleKey,
        minuteBucket: Long
    ): ClockMeasureCache {
        val horizontalPaddingPx = styleKey.env.paddingLeft + styleKey.env.paddingRight
        val widths = perLineFallbacks.map { candidates ->
            FloatArray(candidates.size) { idx ->
                val formatted = StatusBarClockNew.invokeCalendarFormat(
                    session.calendarObj,
                    session.formatMethod,
                    session.context,
                    StringBuilder(candidates[idx])
                )
                ceil(paint.measureText(formatted).toDouble()).toFloat() + horizontalPaddingPx
            }
        }
        return ClockMeasureCache(styleKey, minuteBucket, widths)
    }

    fun resolveSelectedIndices(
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
}

/**
 * Coordinates Super Island hooks, hot-reload view tracking, steady-state collision geometry,
 * and per-minute fallback measurement for the status bar "clock" view.
 */
internal class ClockIslandAvoidanceController(
    private val isConfigured: () -> Boolean,
    private val baseFormatProvider: () -> String
) {

    private val perLineFallbacks by lazy {
        ClockIslandAvoidancePolicy.buildPerLineFallbacks(baseFormatProvider())
    }

    private val measureWorker by lazy {
        AvoidanceMeasureWorker(perLineFallbacks, baseFormatProvider)
    }

    private val clockStates: MutableMap<TextView, ClockAvoidanceState> =
        Collections.synchronizedMap(WeakHashMap())

    @Volatile
    private var hooksReady = false

    @Volatile
    private var avoidanceChoreographer: Choreographer? = null

    @Volatile
    private var avoidanceCheckScheduled = false

    private val islandHostBridge = IslandHostBridge { scheduleAvoidanceCheck() }

    private val avoidanceFrameCallback = Choreographer.FrameCallback {
        avoidanceCheckScheduled = false
        if (isActive) {
            val clocks = synchronized(clockStates) { clockStates.keys.toList() }
            for (clock in clocks) {
                runCatching { evaluateAvoidanceForClock(clock) }
            }
        }
    }

    val isActive: Boolean
        get() = isConfigured() && hooksReady

    fun init() {
        BaseHook.registerHotReloadCleanup { dispose() }
        val restoredClocks = StatusBarClockNew.getHotReloadClockViews(STATE_AVOIDANCE_CLOCK_VIEWS)

        if (!isConfigured()) {
            BaseHook.putHotReloadRuntimeState(STATE_AVOIDANCE_CLOCK_VIEWS, null)
            BaseHook.putHotReloadRuntimeState(STATE_ISLAND_CONTROLLER, null)
            for (clock in restoredClocks) {
                StatusBarClockNew.runOnMainThread { StatusBarClockNew.triggerClockUpdateTime(clock) }
            }
            return
        }

        hooksReady = islandHostBridge.install()
        if (!isActive) return

        for (clock in restoredClocks) {
            registerClockIfNeeded(clock, forceRefreshAfterRestore = true)
        }
    }

    fun registerClockIfNeeded(clock: TextView, forceRefreshAfterRestore: Boolean = false) {
        if (!isActive) return
        val state = synchronized(clockStates) {
            if (clockStates.containsKey(clock)) null
            else ClockAvoidanceState().apply {
                pendingHotReloadRefresh = forceRefreshAfterRestore
                clockStates[clock] = this
            }
        } ?: return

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
        session: ClockFormatSession,
        formatExecutor: ExecutorService,
        onError: () -> Unit
    ): Boolean {
        if (!isActive || perLineFallbacks.isEmpty()) return false

        val textV = session.view
        registerClockIfNeeded(textV)
        val state = synchronized(clockStates) { clockStates[textV] } ?: return false
        state.pendingHotReloadRefresh = false

        val availableWidthPx = islandHostBridge.computeAvailableWidth(textV)
        val targetWidthKey = availableWidthPx ?: WIDTH_NONE
        val requestSeq = state.nextSeq.incrementAndGet()
        state.inFlightTargetWidth = targetWidthKey
        state.lastSubmittedTargetWidth = targetWidthKey

        val styleKey = if (availableWidthPx != null) {
            ClockMeasureStyleKey(
                PaintStyleKey(
                    textV.textSize,
                    textV.typeface,
                    textV.paint.letterSpacing,
                    textV.paint.textScaleX,
                    textV.paint.fontFeatureSettings
                ),
                EnvironmentStyleKey(
                    textV.paddingLeft,
                    textV.paddingRight,
                    textV.textLocale.toLanguageTag(),
                    DateFormat.is24HourFormat(session.context),
                    TimeZone.getDefault().id
                )
            )
        } else null
        val paint = if (availableWidthPx != null) TextPaint(textV.paint) else null
        val request = PendingFormatRequest(session, state, availableWidthPx, styleKey, paint)

        formatExecutor.submit {
            measureWorker.executeFormatJob(request, requestSeq, onError)
        }
        return true
    }

    private fun scheduleAvoidanceCheck() {
        if (!isActive) return
        StatusBarClockNew.runOnMainThread {
            if (isActive && !avoidanceCheckScheduled) {
                val target = avoidanceChoreographer ?: Choreographer.getInstance().also {
                    avoidanceChoreographer = it
                }
                avoidanceCheckScheduled = true
                target.postFrameCallback(avoidanceFrameCallback)
            }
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

    private fun evaluateAvoidanceForClock(clock: TextView) {
        if (!clock.isAttachedToWindow || !clock.isLaidOut) return
        val state = synchronized(clockStates) { clockStates[clock] } ?: return
        val availableWidthPx = islandHostBridge.computeAvailableWidth(clock)
        val targetWidthKey = availableWidthPx ?: WIDTH_NONE

        val alreadyInFlight = state.nextSeq.get() > state.completedMeasureSeq.get() &&
            state.inFlightTargetWidth == targetWidthKey
        if (alreadyInFlight) return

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
        val nextIndices = measureWorker.resolveSelectedIndices(
            measure,
            state.selectedIndices,
            availableWidthPx,
            hysteresisPx
        )
        if (!nextIndices.contentEquals(state.selectedIndices)) {
            StatusBarClockNew.triggerClockUpdateTime(clock)
        }
    }
}
