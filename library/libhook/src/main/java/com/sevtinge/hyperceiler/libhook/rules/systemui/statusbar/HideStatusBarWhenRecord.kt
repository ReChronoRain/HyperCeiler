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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.view.SurfaceControl
import android.view.View
import androidx.core.content.ContextCompat
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.java.Methods
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.java.IMethodHook
import java.util.Collections
import java.util.WeakHashMap

/**
 * Hides the status bar window while MIUI Screen Recorder is actively recording.
 */
object HideStatusBarWhenRecord : BaseHook() {
    private const val LEGACY_STATUS_BAR_CLASS =
        "com.android.systemui.statusbar.phone.MiuiCollapsedStatusBarFragment"
    private const val OS4_STATUS_BAR_VIEW_CLASS =
        "com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView"
    private const val ACTION_RECORD_STATE =
        "com.sevtinge.hyperceiler.module.action.SCREEN_RECORD_STATE"
    private const val EXTRA_RECORDING = "recording"

    private val stateLock = Any()
    private val hiddenViews = WeakHashMap<View, HiddenState>()
    private val registeredViews = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private var recordingActive = false

    /** Stores original view visibility and surface handle for restoration after recording. */
    private class HiddenState(val visibilityBefore: Int, val surface: SurfaceControl?)

    override fun init() {
        registerHotReloadCleanup { releaseForHotReload() }
        if (Build.VERSION.SDK_INT >= 37) {
            hookAllMethods(OS4_STATUS_BAR_VIEW_CLASS, "onAttachedToWindow", object : IMethodHook {
                override fun after(param: HookParam) {
                    val view = param.thisObject as? View
                    if (view != null) registerReceiverForView(view)
                }
            })
        } else {
            hookAllMethods(LEGACY_STATUS_BAR_CLASS, "onViewCreated", object : IMethodHook {
                override fun after(param: HookParam) {
                    val view = param.args.getOrNull(0) as? View
                    if (view != null) registerReceiverForView(view)
                }
            })
        }
    }

    private fun registerReceiverForView(view: View) {
        val context = view.context
        val shouldApplyHidden = synchronized(stateLock) {
            if (!registeredViews.add(view)) return
            recordingActive
        }
        if (shouldApplyHidden) hideView(view)

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action != ACTION_RECORD_STATE) return
                val recording = intent.getBooleanExtra(EXTRA_RECORDING, false)
                synchronized(stateLock) {
                    recordingActive = recording
                }
                if (recording) hideView(view) else restoreAllViews()
            }
        }
        val filter = IntentFilter(ACTION_RECORD_STATE)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        registerReceiverHotReloadCleanup(context, receiver)
    }

    private fun hideView(view: View) {
        synchronized(stateLock) {
            if (hiddenViews.containsKey(view)) {
                view.visibility = View.INVISIBLE
                return
            }
            val visibilityBefore = view.visibility
            val surface = findStatusBarSurface(view)
            val appliedSurface = if (applySurfaceAlpha(surface, 0.0f)) surface else null
            hiddenViews[view] = HiddenState(visibilityBefore, appliedSurface)
            view.visibility = View.INVISIBLE
        }
    }

    private fun restoreAllViews() {
        val entries = synchronized(stateLock) {
            if (hiddenViews.isEmpty()) return
            ArrayList(hiddenViews.entries).also { hiddenViews.clear() }
        }
        entries.forEach { (view, state) ->
            view.visibility = state.visibilityBefore
            val savedSurface = state.surface
            if (savedSurface != null) {
                val targetSurface = if (savedSurface.isValid) savedSurface else findStatusBarSurface(view)
                applySurfaceAlpha(targetSurface, 1.0f)
            }
        }
    }

    private fun releaseForHotReload() {
        synchronized(stateLock) {
            recordingActive = false
        }
        restoreAllViews()
        synchronized(stateLock) {
            registeredViews.clear()
        }
    }

    private fun findStatusBarSurface(view: View): SurfaceControl? {
        return runCatching {
            val viewRoot = Methods.callMethod(view, "getViewRootImpl")
            val surface = if (viewRoot != null) {
                Methods.callMethod(viewRoot, "getSurfaceControl") as? SurfaceControl
            } else {
                null
            }
            if (surface != null && surface.isValid) surface else null
        }.onFailure { err ->
            XposedLog.w(TAG, packageName, "Failed to look up status bar surface", err)
        }.getOrNull()
    }

    private fun applySurfaceAlpha(surface: SurfaceControl?, alpha: Float): Boolean {
        if (surface == null || !surface.isValid) return false
        return runCatching {
            SurfaceControl.Transaction().use { transaction ->
                transaction.setAlpha(surface, alpha)
                transaction.apply()
            }
            true
        }.onFailure { err ->
            XposedLog.w(TAG, packageName, "Failed to set status bar alpha=$alpha", err)
        }.getOrDefault(false)
    }
}
