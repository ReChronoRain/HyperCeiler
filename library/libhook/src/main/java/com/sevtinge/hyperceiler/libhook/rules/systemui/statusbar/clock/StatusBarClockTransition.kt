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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.clock

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DisplayUtils.dp2px
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHooks
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHooks
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getBooleanField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getFloatField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getIntField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import java.lang.ref.WeakReference
import java.lang.reflect.Array as ReflectArray

/**
 * 自定义时钟内容时，在下拉通知中心的前 1/4~1/3 阶段（progress 0.0 -> 0.28）
 * 提供状态栏小时钟与通知中心大时钟之间的淡入淡出 + 高斯模糊过渡动画，消除硬切闪现。
 */
internal object StatusBarClockTransition {
    private const val TAG = "StatusBarClockTransition"
    private const val GHOST_VIEW_TAG = "hc_clock_transition_ghost"

    // 过渡区间放在状态栏到通知中心的前 1/4 ~ 1/3（0.28f）
    private const val TRANSITION_END = 0.28f
    private const val MAX_BLUR_DP = 4.2f
    private const val BLUR_PAD_DP = 10f
    private const val MAX_BLUR_CACHE_PX = 40

    private val mainHandler = Handler(Looper.getMainLooper())
    private val headerLocationTmp = IntArray(2)
    private val clockLocationTmp = IntArray(2)
    private val blurEffectCache: Array<RenderEffect?>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) arrayOfNulls(MAX_BLUR_CACHE_PX + 1) else null

    private var expandControllerRef: WeakReference<Any>? = null
    private var headerControllerRef: WeakReference<Any>? = null
    private var statusBarClockRef: WeakReference<TextView>? = null
    private var bigTimeRef: WeakReference<TextView>? = null
    private var ghostClockRef: WeakReference<TextView>? = null
    private var ghostHostRef: WeakReference<FrameLayout>? = null

    private var bigTimeExpectedAlpha: Float = 1f
    private var lastProgress: Float = 0f
    private var transitionActive: Boolean = false
    private var lastGhostBlurBucket: Int = 0
    private var lastBigBlurBucket: Int = 0
    private var statusBarStartColor: Int = Color.WHITE
    private var ghostStyleCaptured: Boolean = false

    private var viewPropertyAlpha: Any? = null
    private var viewPropertyAlphaArray: Any? = null
    private var viewPropertyResolved = false

    fun init(classLoader: ClassLoader, packageName: String) {
        val expandCls = loadClassOrNull(
            "com.android.systemui.controlcenter.shade.NotificationHeaderExpandController",
            classLoader
        ) ?: return
        val callbackCls = loadClassOrNull(
            "com.android.systemui.controlcenter.shade.NotificationHeaderExpandController\$notificationCallback\$1",
            classLoader
        ) ?: return
        val visibilityCollectorCls = loadClassOrNull(
            "com.android.systemui.controlcenter.shade.NotificationHeaderExpandController\$start\$1\$1",
            classLoader
        )

        BaseHook.registerHotReloadCleanup {
            cleanupOnHotReload()
        }

        // 1. 跟随通知中心展开进度 progress (0..1) 实时驱动淡入淡出 + 模糊过渡
        runCatching {
            callbackCls.declaredMethods.filter {
                it.name == "onExpansionChanged" && it.parameterCount == 1
            }.createAfterHooks { param ->
                val progress = param.args[0] as? Float ?: return@createAfterHooks
                val expandController = param.thisObject.getObjectFieldOrNull("this\$0") ?: return@createAfterHooks
                val headerController = resolveHeaderController(expandController) ?: return@createAfterHooks
                expandControllerRef = WeakReference(expandController)
                headerControllerRef = WeakReference(headerController)
                lastProgress = progress
                updateTransition(expandController, headerController, progress, classLoader)
            }
        }.onFailure {
            XposedLog.e(TAG, packageName, "Failed to hook onExpansionChanged: ${it.message}")
        }

        // 2. 仅在切换到控制中心（switching == true）时复位；竖屏通知中心下拉/收起时不因 appearance 变化提前中断过渡
        runCatching {
            callbackCls.declaredMethods.filter {
                it.name == "onAppearanceChanged" && it.parameterCount == 2
            }.createAfterHooks { param ->
                val expandController = param.thisObject.getObjectFieldOrNull("this\$0") ?: return@createAfterHooks
                val headerController = resolveHeaderController(expandController) ?: return@createAfterHooks
                expandControllerRef = WeakReference(expandController)
                headerControllerRef = WeakReference(headerController)
                val switching = runCatching { headerController.getBooleanField("switching") }.getOrDefault(false)
                if (switching) {
                    resetTransition(headerController)
                }
            }
        }.onFailure {
            XposedLog.e(TAG, packageName, "Failed to hook onAppearanceChanged: ${it.message}")
        }

        // 3. 拦截对 notificationBigTime 的 Folme 透明度动画，防止在过渡区间（含收起末帧 progress == 0 且
        //    notificationHeaderView 仍可见时）把 bigTime.alpha 闪设回 1.0。
        runCatching {
            expandCls.declaredMethods.filter {
                it.name == "access\$startFolmeAnimationAlpha" && it.parameterCount == 5
            }.createBeforeHooks { param ->
                val expandController = param.args[0] ?: return@createBeforeHooks
                val view = param.args[1] as? View ?: return@createBeforeHooks
                val headerController = resolveHeaderController(expandController) ?: return@createBeforeHooks
                val bigTime = headerController.getObjectFieldOrNull("notificationBigTime") as? TextView
                    ?: return@createBeforeHooks
                if (view !== bigTime) return@createBeforeHooks

                bigTimeRef = WeakReference(bigTime)
                val targetAlpha = param.args[3] as? Float ?: return@createBeforeHooks
                bigTimeExpectedAlpha = targetAlpha

                if (targetAlpha <= 0.01f) {
                    resetTransition(headerController)
                    return@createBeforeHooks
                }

                val notifHeader = headerController.getObjectFieldOrNull("notificationHeaderView") as? View
                val notifVisible = notifHeader == null || notifHeader.visibility == View.VISIBLE
                val progress = runCatching { expandController.getFloatField("progress") }
                    .getOrDefault(lastProgress)
                if (notifVisible && progress < TRANSITION_END) {
                    val statusBarClock = expandController
                        .getObjectFieldOrNull("miuiPhoneStatusBarClockController")
                        ?.getObjectFieldOrNull("statusBarClock") as? TextView
                    if (canRunCrossfade(expandController, headerController, statusBarClock, bigTime)) {
                        cancelFolmeAlpha(param.args[2], classLoader)
                        param.result = null
                    }
                }
            }
        }.onFailure {
            XposedLog.e(TAG, packageName, "Failed to hook access\$startFolmeAnimationAlpha: ${it.message}")
        }

        // 4. 捕获首次下拉前的 expandController / headerController 引用
        runCatching {
            expandCls.declaredMethods.filter {
                it.name == "updateNotificationLocation" && it.parameterCount == 0
            }.createAfterHooks { param ->
                val expandController = param.thisObject ?: return@createAfterHooks
                val headerController = resolveHeaderController(expandController) ?: return@createAfterHooks
                expandControllerRef = WeakReference(expandController)
                headerControllerRef = WeakReference(headerController)
            }
        }

        // 5. 在 NotificationHeaderExpandController 切换 notificationHeaderView 可见性（并与状态栏 ViewRootSync 同步首/末帧）时：
        //    - 变为 VISIBLE 时抢先准备首帧（ghost alpha=1, bigTime alpha=0），消除展开首帧闪现；
        //    - 变为 GONE/INVISIBLE 时与状态栏时钟恢复同帧复位，消除收起末帧闪现。
        if (visibilityCollectorCls != null) {
            runCatching {
                visibilityCollectorCls.declaredMethods.filter {
                    it.name == "emit" && it.parameterCount == 2
                }.createAfterHooks { param ->
                    val visibility = (param.args[0] as? Number)?.toInt() ?: return@createAfterHooks
                    val expandController = param.thisObject.getObjectFieldOrNull("this\$0") ?: return@createAfterHooks
                    val headerController = resolveHeaderController(expandController) ?: return@createAfterHooks
                    expandControllerRef = WeakReference(expandController)
                    headerControllerRef = WeakReference(headerController)

                    if (visibility == View.VISIBLE) {
                        val progress = runCatching { expandController.getFloatField("progress") }
                            .getOrDefault(lastProgress)
                        if (progress < TRANSITION_END) {
                            updateTransition(
                                expandController,
                                headerController,
                                progress.coerceAtLeast(0f),
                                classLoader
                            )
                        }
                    } else {
                        resetTransition(headerController)
                    }
                }
            }.onFailure {
                XposedLog.e(TAG, packageName, "Failed to hook start\$1\$1.emit: ${it.message}")
            }
        }
    }

    /**
     * 每秒时钟刷新时同步刷新正在过渡中的幽灵小时钟文本（支持拖拽停顿期间秒数照常跳动）。
     */
    fun syncGhostTextIfVisible() {
        val ghost = ghostClockRef?.get() ?: return
        if (ghost.visibility != View.VISIBLE) return
        val sbClock = statusBarClockRef?.get() ?: return
        val newText = sbClock.text
        if (!TextUtils.equals(ghost.text, newText)) {
            ghost.text = newText
        }
    }

    private fun resolveHeaderController(expandController: Any): Any? {
        val lazy = expandController.getObjectFieldOrNull("headerController") ?: return null
        return runCatching { lazy.callMethod("get") }.getOrNull()
    }

    private fun updateTransition(
        expandController: Any,
        headerController: Any,
        progress: Float,
        classLoader: ClassLoader
    ) {
        val bigTime = headerController.getObjectFieldOrNull("notificationBigTime") as? TextView ?: return
        bigTimeRef = WeakReference(bigTime)

        val statusBarClock = expandController
            .getObjectFieldOrNull("miuiPhoneStatusBarClockController")
            ?.getObjectFieldOrNull("statusBarClock") as? TextView
        if (statusBarClock != null) {
            statusBarClockRef = WeakReference(statusBarClock)
        }

        // 仅在桌面/应用下拉通知中心（竖屏、非锁屏、非控制中心横向切换、非焦点通知遮挡、且自定义内容确实不同）时启用过渡
        if (!canRunCrossfade(expandController, headerController, statusBarClock, bigTime)) {
            if (transitionActive) {
                resetTransition(headerController)
            } else {
                hideGhostView()
                setViewBlur(bigTime, 0, isGhost = false)
            }
            return
        }

        val sbClock = statusBarClock!!
        val headerView = headerController.getObjectFieldOrNull("headerView") as? FrameLayout ?: return
        val notifHeader = headerController.getObjectFieldOrNull("notificationHeaderView") as? View

        // 只有当 notificationHeaderView 已经不可见时才在 progress <= 0 处复位；
        // 收起过程中 progress 到达 0 但 notificationHeaderView 尚未隐藏的那几帧必须保持 ghost=1 / bigTime=0，
        // 等到 start$1$1.emit(GONE) 与状态栏时钟同帧切换时再统一复位，彻底杜绝收起末帧闪现大时钟。
        if (notifHeader != null && notifHeader.visibility != View.VISIBLE) {
            if (transitionActive) {
                resetTransition(headerController)
            } else {
                hideGhostView()
            }
            return
        }

        val clampedProgress = progress.coerceIn(0f, 1f)
        if (clampedProgress >= TRANSITION_END) {
            if (transitionActive) {
                transitionActive = false
                ghostStyleCaptured = false
                hideGhostView()
                setViewBlur(bigTime, 0, isGhost = false)
                bigTime.alpha = if (bigTimeExpectedAlpha > 0.01f) bigTimeExpectedAlpha else 1f
            }
            return
        }

        // === 进入前 1/4 ~ 1/3 过渡区间：0 <= clampedProgress < TRANSITION_END ===
        val enteringZone = !transitionActive
        transitionActive = true
        if (enteringZone) {
            // 确保 Folme 不会在过渡区把 bigTime.alpha 强拉回 1.0
            cancelFolmeAlpha(headerController.getObjectFieldOrNull("notificationBigTimeFolme"), classLoader)
            if (bigTimeExpectedAlpha <= 0.01f) {
                bigTimeExpectedAlpha = 1f
            }
            statusBarStartColor = sbClock.currentTextColor
            ghostStyleCaptured = false
        }

        val ghost = ensureGhostView(headerView, sbClock) ?: return
        val padPx = dp2px(BLUR_PAD_DP)
        if (!ghostStyleCaptured || enteringZone) {
            syncGhostStyleAndSize(ghost, sbClock, padPx)
            ghostStyleCaptured = true
        } else if (!TextUtils.equals(ghost.text, sbClock.text)) {
            ghost.text = sbClock.text
        }

        val t = (clampedProgress / TRANSITION_END).coerceIn(0f, 1f)
        val maxBlurPx = dp2px(MAX_BLUR_DP).toFloat().coerceAtLeast(1f)

        // 1. 幽灵小时钟（原状态栏时钟内容）：高重叠对称淡出 + 适度渐进模糊，避免中段透明度塌陷变淡
        //    t=0.5 时 ghost=0.66、big=0.66，合成不透明度始终 >= 0.88
        val ghostFade = smoothstep(0.24f, 0.90f, t)
        val ghostAlpha = (1f - ghostFade).coerceIn(0f, 1f)
        val ghostBlurBucket = (maxBlurPx * smoothstep(0.08f, 0.88f, t) + 0.5f).toInt()
        val bigScale = bigTime.scaleX.coerceIn(1f, 2.5f)
        val ghostScale = 1f + (bigScale - 1f) * 0.45f

        // 2. 通知中心大时钟（新内容）：提前淡入并与小时钟高重叠衔接，再由模糊收束至清晰
        val bigFade = smoothstep(0.10f, 0.76f, t)
        val bigAlpha = (bigFade * bigTimeExpectedAlpha).coerceIn(0f, 1f)
        val bigBlurBucket = (maxBlurPx * (1f - smoothstep(0.12f, 0.92f, t)) + 0.5f).toInt()

        // 3. 计算与原生大时钟完全一致的起点与位移轨迹
        positionGhostView(ghost, headerView, sbClock, expandController, clampedProgress, padPx, ghostScale)

        // 4. 颜色同步过渡（从状态栏文字色柔和过渡至通知中心时钟色）
        val blendedColor = blendArgb(statusBarStartColor, bigTime.currentTextColor, smoothstep(0.0f, 0.65f, t))
        if (ghost.currentTextColor != blendedColor) {
            ghost.setTextColor(blendedColor)
        }

        if (ghostAlpha > 0.005f) {
            if (ghost.visibility != View.VISIBLE) {
                ghost.visibility = View.VISIBLE
            }
            ghost.alpha = ghostAlpha
            setViewBlur(ghost, ghostBlurBucket, isGhost = true)
        } else {
            if (ghost.visibility != View.GONE) {
                ghost.visibility = View.GONE
            }
            ghost.alpha = 0f
            setViewBlur(ghost, 0, isGhost = true)
        }

        bigTime.alpha = bigAlpha
        setViewBlur(bigTime, if (bigAlpha > 0.005f) bigBlurBucket else 0, isGhost = false)
    }

    private fun canRunCrossfade(
        expandController: Any,
        headerController: Any,
        statusBarClock: TextView?,
        bigTime: TextView
    ): Boolean {
        if (statusBarClock == null) return false

        // 正在控制中心/通知中心之间切换时不触发
        val switching = runCatching { headerController.getBooleanField("switching") }.getOrDefault(false)
        if (switching) return false

        // 仅在普通下拉（StatusBarState.SHADE == 0）触发，锁屏下不干预
        val barState = runCatching {
            expandController.getObjectFieldOrNull("statusBarStateController")?.callMethod("getState") as? Int
        }.getOrNull() ?: 0
        if (barState != 0) return false

        // 仅竖屏模式（与原生 NotificationHeaderExpandController 的竖屏大时钟动画条件保持一致）
        val ctx = expandController.getObjectFieldOrNull("context") as? Context ?: bigTime.context
        if (ctx.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) return false

        // 焦点通知/灵动岛遮挡状态栏时钟时不触发
        val focusedShowing = runCatching {
            expandController.getObjectFieldOrNull("focusedNotifPromptController")
                ?.getBooleanField("mIsFocusedNotifPromptShowing") ?: false
        }.getOrDefault(false)
        if (focusedShowing) return false

        // 有悬浮通知（HeadsUp）时原生会隐藏大时钟，不干预
        val hasHeadsUp = runCatching {
            expandController.getObjectFieldOrNull("headsUpManager")?.callMethod("getTopEntry") != null
        }.getOrDefault(false)
        if (hasHeadsUp) return false

        // 仅当状态栏时钟与通知中心时钟内容/行数确实不同（即用户自定义了时钟内容）时才启用
        val sText = statusBarClock.text
        val bText = bigTime.text
        if (sText.isNullOrEmpty() || bText.isNullOrEmpty()) return false
        return !TextUtils.equals(sText, bText) || statusBarClock.lineCount != bigTime.lineCount
    }

    private fun ensureGhostView(headerView: FrameLayout, statusBarClock: TextView): TextView? {
        val existing = ghostClockRef?.get()
        if (existing != null && existing.parent === headerView) {
            return existing
        }
        // 热重载后复用或清理旧 tag 视图
        val tagged = headerView.findViewWithTag<View>(GHOST_VIEW_TAG) as? TextView
        if (tagged != null) {
            ghostClockRef = WeakReference(tagged)
            ghostHostRef = WeakReference(headerView)
            return tagged
        }

        headerView.clipChildren = false
        headerView.clipToPadding = false

        val ghost = TextView(statusBarClock.context).apply {
            tag = GHOST_VIEW_TAG
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isClickable = false
            isFocusable = false
        }
        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        )
        headerView.addView(ghost, lp)
        ghostClockRef = WeakReference(ghost)
        ghostHostRef = WeakReference(headerView)
        return ghost
    }

    private fun syncGhostStyleAndSize(ghost: TextView, sbClock: TextView, padPx: Int) {
        ghost.typeface = sbClock.typeface
        ghost.fontFeatureSettings = sbClock.fontFeatureSettings
        ghost.paintFlags = sbClock.paintFlags
        ghost.setTextSize(TypedValue.COMPLEX_UNIT_PX, sbClock.textSize)
        ghost.includeFontPadding = sbClock.includeFontPadding
        ghost.setLineSpacing(sbClock.lineSpacingExtra, sbClock.lineSpacingMultiplier)
        ghost.gravity = sbClock.gravity
        ghost.textAlignment = sbClock.textAlignment
        ghost.letterSpacing = sbClock.letterSpacing
        val sbMaxLines = sbClock.maxLines
        if (sbMaxLines == 1) {
            ghost.isSingleLine = true
        } else {
            ghost.isSingleLine = false
            ghost.maxLines = sbMaxLines
        }
        ghost.setPadding(
            sbClock.paddingLeft + padPx,
            sbClock.paddingTop + padPx,
            sbClock.paddingRight + padPx,
            sbClock.paddingBottom + padPx
        )
        ghost.text = sbClock.text

        val targetW = (sbClock.width.coerceAtLeast(1) + padPx * 2)
        val targetH = (sbClock.height.coerceAtLeast(1) + padPx * 2)
        val lp = ghost.layoutParams
        if (lp != null && (lp.width != targetW || lp.height != targetH)) {
            lp.width = targetW
            lp.height = targetH
            ghost.layoutParams = lp
        }
        if (ghost.width != targetW || ghost.height != targetH) {
            val wSpec = View.MeasureSpec.makeMeasureSpec(targetW, View.MeasureSpec.EXACTLY)
            val hSpec = View.MeasureSpec.makeMeasureSpec(targetH, View.MeasureSpec.EXACTLY)
            ghost.measure(wSpec, hSpec)
            ghost.layout(0, 0, targetW, targetH)
        }
    }

    private fun positionGhostView(
        ghost: TextView,
        headerView: FrameLayout,
        sbClock: TextView,
        expandController: Any,
        progress: Float,
        padPx: Int,
        scale: Float
    ) {
        headerView.getLocationOnScreen(headerLocationTmp)
        val cachedRealLoc = expandController.getObjectFieldOrNull("realClockLocation") as? IntArray
        val sx: Int
        val sy: Int
        if (cachedRealLoc != null && cachedRealLoc.size >= 2 && (cachedRealLoc[0] != 0 || cachedRealLoc[1] != 0)) {
            sx = cachedRealLoc[0]
            sy = cachedRealLoc[1]
        } else {
            sbClock.getLocationOnScreen(clockLocationTmp)
            sx = clockLocationTmp[0]
            sy = clockLocationTmp[1]
        }

        val notifTx = runCatching { expandController.getIntField("notificationTranslationX") }.getOrDefault(0)
        val bigTimeTy = runCatching { expandController.getIntField("bigTimeTranslationY") }.getOrDefault(0)

        // progress = 0 时完全重合于状态栏小时钟；下滑时沿大时钟的位移向量同向滑出
        val originX = (sx - headerLocationTmp[0] - padPx).toFloat()
        val originY = (sy - headerLocationTmp[1] - padPx).toFloat()
        val deltaX = -notifTx * progress
        val deltaY = -bigTimeTy * progress

        val isRtl = headerView.layoutDirection == View.LAYOUT_DIRECTION_RTL
        ghost.pivotX = if (isRtl) (ghost.width - padPx).toFloat().coerceAtLeast(0f) else padPx.toFloat()
        ghost.pivotY = ghost.height * 0.5f
        ghost.translationX = originX + deltaX
        ghost.translationY = originY + deltaY
        ghost.scaleX = scale
        ghost.scaleY = scale
    }

    private fun resetTransition(headerController: Any?) {
        transitionActive = false
        ghostStyleCaptured = false
        hideGhostView()
        val bigTime = (headerController?.getObjectFieldOrNull("notificationBigTime") as? TextView)
            ?: bigTimeRef?.get()
        if (bigTime != null) {
            setViewBlur(bigTime, 0, isGhost = false)
            if (bigTimeExpectedAlpha > 0.01f && bigTime.alpha < bigTimeExpectedAlpha) {
                bigTime.alpha = bigTimeExpectedAlpha
            }
        }
    }

    private fun hideGhostView() {
        val ghost = ghostClockRef?.get() ?: return
        if (ghost.visibility != View.GONE) {
            ghost.visibility = View.GONE
        }
        ghost.alpha = 0f
        setViewBlur(ghost, 0, isGhost = true)
    }

    private fun setViewBlur(view: View, radiusPx: Int, isGhost: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val bucket = radiusPx.coerceIn(0, MAX_BLUR_CACHE_PX)
        if (isGhost) {
            if (lastGhostBlurBucket == bucket) return
            lastGhostBlurBucket = bucket
        } else {
            if (lastBigBlurBucket == bucket) return
            lastBigBlurBucket = bucket
        }

        if (bucket <= 0) {
            view.setRenderEffect(null)
            return
        }

        val cache = blurEffectCache ?: return
        var effect = cache[bucket]
        if (effect == null) {
            val r = bucket.toFloat()
            effect = RenderEffect.createBlurEffect(r, r, Shader.TileMode.DECAL)
            cache[bucket] = effect
        }
        view.setRenderEffect(effect)
    }

    private fun cancelFolmeAlpha(folme: Any?, classLoader: ClassLoader) {
        if (folme == null) return
        runCatching {
            if (!viewPropertyResolved) {
                viewPropertyResolved = true
                val vpCls = loadClassOrNull("miuix.animation.property.ViewProperty", classLoader)
                val fpCls = loadClassOrNull("miuix.animation.property.FloatProperty", classLoader)
                val alphaProp = vpCls?.getField("ALPHA")?.get(null)
                if (alphaProp != null && fpCls != null) {
                    viewPropertyAlpha = alphaProp
                    val arr = ReflectArray.newInstance(fpCls, 1)
                    ReflectArray.set(arr, 0, alphaProp)
                    viewPropertyAlphaArray = arr
                }
            }
            val arr = viewPropertyAlphaArray ?: return
            val state = folme.callMethod("state") ?: return
            state.callMethod("cancel", arr)
        }
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val k = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return k * k * (3f - 2f * k)
    }

    private fun blendArgb(fromColor: Int, toColor: Int, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f)
        val inv = 1f - f
        val a = (Color.alpha(fromColor) * inv + Color.alpha(toColor) * f + 0.5f).toInt()
        val r = (Color.red(fromColor) * inv + Color.red(toColor) * f + 0.5f).toInt()
        val g = (Color.green(fromColor) * inv + Color.green(toColor) * f + 0.5f).toInt()
        val b = (Color.blue(fromColor) * inv + Color.blue(toColor) * f + 0.5f).toInt()
        return Color.argb(a, r, g, b)
    }

    private fun cleanupOnHotReload() {
        val ghost = ghostClockRef?.get()
        val host = ghostHostRef?.get()
        val bigTime = bigTimeRef?.get()
        val restoreAlpha = bigTimeExpectedAlpha

        transitionActive = false
        ghostStyleCaptured = false
        lastGhostBlurBucket = 0
        lastBigBlurBucket = 0
        expandControllerRef = null
        headerControllerRef = null
        statusBarClockRef = null
        bigTimeRef = null
        ghostClockRef = null
        ghostHostRef = null

        val cleanupAction = Runnable {
            runCatching {
                if (ghost != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        ghost.setRenderEffect(null)
                    }
                    (ghost.parent as? ViewGroup)?.removeView(ghost)
                } else if (host != null) {
                    host.findViewWithTag<View>(GHOST_VIEW_TAG)?.let { stale ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            stale.setRenderEffect(null)
                        }
                        host.removeView(stale)
                    }
                }
                if (bigTime != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        bigTime.setRenderEffect(null)
                    }
                    if (restoreAlpha > 0.01f) {
                        bigTime.alpha = restoreAlpha
                    }
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cleanupAction.run()
        } else {
            mainHandler.post(cleanupAction)
        }
    }
}

