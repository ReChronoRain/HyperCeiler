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
package com.sevtinge.hyperceiler.libhook.rules.systemui.lockscreen

import android.view.MotionEvent
import com.sevtinge.hyperceiler.common.log.XposedLog
import io.github.lingqiqi5211.ezhooktool.core.callMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getBooleanFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getFloatField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getIntField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setBooleanField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.setFloatField
import java.lang.ref.WeakReference

/** Routes lock screen touch events to the tablet bottom-right camera shortcut plugin. */
internal object PadLockScreenCameraTouch {
    private const val FIELD_MOVE_HELPER = "keyguardMoveHelper"
    private const val FIELD_DEFAULT_THEME = "isDefaultTheme"
    private const val FIELD_BOUNCER_SHOWING = "keyguardBouncerShowing"
    private const val METHOD_GET_PANEL_VC = "getKeyguardPanelViewController"
    private const val METHOD_ON_TOUCH_EVENT = "onTouchEvent"
    private const val WAKEFULNESS_AWAKE = 2

    fun install(tag: String, pkgName: String) {
        val touchHandlerClass =
            loadClassOrNull("com.android.systemui.shade.NotificationPanelViewController\$TouchHandler")
        val panelInjectorClass =
            loadClassOrNull("com.android.keyguard.injector.KeyguardPanelViewInjector")

        touchHandlerClass?.findMethodOrNull {
            name("onInterceptTouchEvent")
            paramCount(1)
        }?.createAfterHook { param ->
            runCatching {
                handleTouchIntercept(param)
            }.onFailure {
                XposedLog.w(tag, pkgName, "Failed to forward shortcut touch down", it)
            }
        }

        panelInjectorClass?.findMethodOrNull {
            name(METHOD_ON_TOUCH_EVENT)
            paramCount(7)
        }?.createBeforeHook { param ->
            runCatching {
                handlePanelTouch(param)
            }.onFailure {
                XposedLog.w(tag, pkgName, "Failed to handle shortcut touch event", it)
            }
        }

        panelInjectorClass?.findMethodOrNull {
            name("resetWindowAnimationAlpha")
            paramCount(1)
        }?.createBeforeHook { param ->
            runCatching { handleResetAlpha(param) }
        }
    }

    private fun handleTouchIntercept(param: HookParam) {
        val event = param.args[0] as? MotionEvent
        if (event == null || event.actionMasked != MotionEvent.ACTION_DOWN) return

        val kgTouchInjector = resolveKeyguardTouchInjector(param.thisObject) ?: return
        val qsExpanded = (kgTouchInjector.getObjectFieldOrNull("qsController")
            ?.callMethodOrNull("getExpanded") as? Boolean) ?: false
        if (kgTouchInjector.getIntField("barState") != 1 || qsExpanded) return

        val panelInjector = kgTouchInjector.getObjectFieldOrNull("keyguardPanelViewInjector")
        if (panelInjector == null || panelInjector.getObjectFieldOrNull(FIELD_MOVE_HELPER) != null) return
        PadLockScreenCamera.panelViewInjectorRef = WeakReference(panelInjector)

        if (!canForwardInterceptTouch(panelInjector)) return
        val plugin = PadLockScreenCamera.getActiveShortcutPlugin() ?: return
        val touched = (plugin.callMethodOrNull(METHOD_ON_TOUCH_EVENT, event) as? Boolean) ?: false
        PadLockScreenCamera.isTouchShortcutIcon = touched
        val bottomAreaInjector =
            PadLockScreenCameraSupport.getLazyValue(panelInjector, "keyguardBottomAreaInjector\$delegate")
        if (touched && bottomAreaInjector != null) {
            bottomAreaInjector.setFloatField("mTouchDownX", event.x)
            bottomAreaInjector.setFloatField("mTouchDownY", event.y)
            bottomAreaInjector.setBooleanField("mTouchAtKeyguardBottomArea", true)
        }
    }

    private fun resolveKeyguardTouchInjector(touchHandler: Any): Any? =
        touchHandler.getObjectFieldOrNull("this\$0")
            ?.getObjectFieldOrNull("mTouchHandlerInjector")
            ?.getObjectFieldOrNull("keyguardPanelViewTouchHandlerInjector")

    private fun canForwardInterceptTouch(panelInjector: Any): Boolean {
        if ((panelInjector.callMethodOrNull("isShowEditLoading") as? Boolean) == true) return false
        val bottomAreaInjector =
            PadLockScreenCameraSupport.getLazyValue(panelInjector, "keyguardBottomAreaInjector\$delegate")
        val inEditorMode = (bottomAreaInjector?.getObjectFieldOrNull("keyguardEditor")
            ?.callMethodOrNull("isInEnterAndExitEditorMode") as? Boolean) ?: false
        val kpvc = panelInjector.callMethodOrNull(METHOD_GET_PANEL_VC)
        return !inEditorMode && kpvc?.getBooleanFieldOrNull(FIELD_DEFAULT_THEME) == true
    }

    private fun handlePanelTouch(param: HookParam) {
        val panelInjector = param.thisObject
        if (panelInjector.getObjectFieldOrNull(FIELD_MOVE_HELPER) != null) return
        PadLockScreenCamera.panelViewInjectorRef = WeakReference(panelInjector)

        val event = param.args[0] as? MotionEvent ?: return
        val action = event.actionMasked
        val active = PadLockScreenCamera.isShortcutMoving || PadLockScreenCamera.isTouchShortcutIcon
        if (!active && action != MotionEvent.ACTION_DOWN) return

        val plugin = PadLockScreenCamera.getActiveShortcutPlugin() ?: return
        val kpvc = panelInjector.callMethodOrNull(METHOD_GET_PANEL_VC) ?: return
        if (kpvc.getBooleanFieldOrNull(FIELD_DEFAULT_THEME) != true) {
            resetTouchFlagsOnEnd(action)
            return
        }

        val editor = panelInjector.getObjectFieldOrNull("safemodeKeyguardEditor")
            ?.callMethodOrNull("getEditor")
        if (isPanelTouchBlocked(param, panelInjector, kpvc, editor)) {
            val isEnd = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
            if (PadLockScreenCamera.isShortcutMoving && isEnd) {
                plugin.callMethodOrNull(METHOD_ON_TOUCH_EVENT, event)
                resetTouchFlags()
            }
            return
        }
        forwardActivePanelTouch(param, panelInjector, plugin, editor, event, action)
    }

    private fun isPanelTouchBlocked(
        param: HookParam,
        panelInjector: Any,
        kpvc: Any,
        editor: Any?
    ): Boolean {
        val expanding = param.args[4] as? Boolean ?: false
        val qsExpanded = param.args[5] as? Boolean ?: false
        val dozing = param.args[6] as? Boolean ?: false
        val bouncerShowing = kpvc.getBooleanFieldOrNull(FIELD_BOUNCER_SHOWING) ?: false
        val inEditorMode =
            (editor?.callMethodOrNull("isInEnterAndExitEditorMode") as? Boolean) ?: false
        val magazineVisible = panelInjector.getObjectFieldOrNull("lockScreenMagazineController")
            ?.getBooleanFieldOrNull("mLockScreenMagazinePreViewVisible") ?: false
        return (!PadLockScreenCamera.isShortcutMoving && expanding) ||
            qsExpanded || dozing || bouncerShowing || editor == null ||
            inEditorMode || magazineVisible || PadLockScreenCameraSupport.isSafemodeLevel()
    }

    private fun forwardActivePanelTouch(
        param: HookParam,
        panelInjector: Any,
        plugin: Any,
        editor: Any?,
        event: MotionEvent,
        action: Int
    ) {
        val npvc = panelInjector.callMethodOrNull("getNotificationPanelViewController")
        val expandedFraction = runCatching {
            npvc?.getFloatField("mExpandedFraction") ?: 1.0f
        }.getOrDefault(1.0f)
        val flinging = (npvc?.callMethodOrNull("isFlinging") as? Boolean) ?: false
        if (!PadLockScreenCamera.isShortcutMoving && (expandedFraction < 1.0f || flinging)) return

        val handled = (plugin.callMethodOrNull(METHOD_ON_TOUCH_EVENT, event) as? Boolean) ?: false
        PadLockScreenCamera.isTouchShortcutIcon = handled
        PadLockScreenCamera.isShortcutMoving = handled
        if (handled) {
            editor?.callMethodOrNull("cancelLongPressAction", true)
            param.result = true
        } else {
            resetTouchFlagsOnEnd(action)
        }
    }

    private fun handleResetAlpha(param: HookParam) {
        val panelInjector = param.thisObject
        val invalid = panelInjector.getObjectFieldOrNull(FIELD_MOVE_HELPER) != null ||
            !PadLockScreenCamera.isShortcutMoving
        if (invalid) return

        val wakefulness = panelInjector.getObjectFieldOrNull("wakefulnessLifecycle")
            ?.getIntField("mWakefulness")
        val kpvc = panelInjector.callMethodOrNull(METHOD_GET_PANEL_VC)
        val bouncerShowing = kpvc?.getBooleanFieldOrNull(FIELD_BOUNCER_SHOWING) ?: false
        val occluded = kpvc?.getBooleanFieldOrNull("keyguardOccluded") ?: false
        if (wakefulness == WAKEFULNESS_AWAKE && kpvc != null && !bouncerShowing && !occluded) {
            param.result = null
        }
    }

    private fun resetTouchFlagsOnEnd(action: Int) {
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            resetTouchFlags()
        }
    }

    private fun resetTouchFlags() {
        PadLockScreenCamera.isShortcutMoving = false
        PadLockScreenCamera.isTouchShortcutIcon = false
    }
}
