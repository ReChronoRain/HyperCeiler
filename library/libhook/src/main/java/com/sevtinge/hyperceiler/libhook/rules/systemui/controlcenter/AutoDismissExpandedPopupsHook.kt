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
package com.sevtinge.hyperceiler.libhook.rules.systemui.controlcenter

import android.os.Handler
import android.os.Looper
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreAndroidVersion
import io.github.lingqiqi5211.ezhooktool.core.callMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.findAllMethods
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.common.HookParam
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHooks
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getBooleanFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import java.util.IdentityHashMap

object AutoDismissExpandedPopupsHook : BaseHook() {
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private val pending = IdentityHashMap<Any, Dismissal>()
    private val showTime by lazy {
        PrefsBridge.getInt("system_ui_control_center_expand_notification_show_time", 45) * 100L
    }

    override fun init() {
        val owner = if (isMoreAndroidVersion(36)) {
            loadClass($$"com.android.systemui.statusbar.notification.headsup.HeadsUpManagerImpl$HeadsUpEntry")
        } else {
            loadClass($$"com.android.systemui.statusbar.phone.HeadsUpManagerPhone$HeadsUpEntryPhone")
        }
        owner.findMethod { name("updateEntry") }.createAfterHook {
            if (it.hasThrowable || it.isSkipped) return@createAfterHook
            val head = it.thisObject
            val expanded = head.expanded() == true
            update(head, if (expanded) head.getObjectFieldOrNull("mEntry") else null, expanded)
        }
        loadClass("com.android.systemui.statusbar.phone.StatusBarNotificationPresenter")
            .findAllMethods { name("onExpandClicked") }.createHooks {
                after { if (!it.hasThrowable && !it.isSkipped) onExpand(it) }
            }
    }

    private fun onExpand(param: HookParam) {
        // API 37 passes (row, EntryAdapter, expanded), earlier releases (NotificationEntry, expanded).
        if (param.args.size !in 2..3) return
        val expanded = param.args.lastOrNull() as? Boolean ?: return
        val presenter = param.thisObject
        if (presenter.getObjectFieldOrNull("mKeyguardStateController")
                ?.getBooleanFieldOrNull("mShowing") != false) return
        val adapter = if (param.args.size == 3) (param.args[1] ?: return) else null
        val entry = if (adapter != null) adapter.callMethodOrNull("getEntry") else param.args[0]
        if (entry == null) return
        val key = (if (adapter != null) adapter.callMethodOrNull("getKey")
                   else entry.getObjectFieldOrNull("mKey")) as? String ?: return
        val head = presenter.getObjectFieldOrNull("mHeadsUpManager")
            ?.callMethodOrNull("getHeadsUpEntry", key) ?: return
        update(head, entry, expanded)
    }

    private fun Any.expanded() = getBooleanFieldOrNull("mExpanded") ?: getBooleanFieldOrNull("expanded")

    private fun Any.removal() = (getObjectFieldOrNull("mRemoveRunnable")
        ?: getObjectFieldOrNull("mRemoveAlertRunnable")) as? Runnable

    private fun Any.eligible(entry: Any): Boolean {
        val active = getBooleanFieldOrNull("mRemoteInputActive")
            ?: getBooleanFieldOrNull("remoteInputActive")
        return active == false && entry.callMethodOrNull("isRowPinned") == true
    }

    // These are SystemUI view callbacks. Only touch their state on the UI looper.
    private fun update(head: Any, entry: Any?, expanded: Boolean) {
        if (Looper.myLooper() !== Looper.getMainLooper()) return
        val previous = pending[head]
        val action = if (expanded && entry != null && head.eligible(entry)) head.removal() else null
        val extended = action != null && head.getBooleanFieldOrNull("extended") == true
        if (previous != null) {
            if (action != null && previous.action === action && previous.entry === entry &&
                previous.extended == extended) return
            pending.remove(head)
            handler.removeCallbacks(previous)
        }
        if (action == null || entry == null) return
        val task = Dismissal(head, entry, action, extended)
        pending[head] = task
        if (!handler.postDelayed(task, if (extended) 10_000L else showTime)) pending.remove(head)
    }

    private class Dismissal(
        val head: Any, val entry: Any, val action: Runnable, val extended: Boolean
    ) : Runnable {
        override fun run() {
            if (pending[head] !== this) return
            pending.remove(head)
            // SystemUI can pool this object, collapse the row, or start a reply while waiting.
            if (head.getObjectFieldOrNull("mEntry") === entry && head.removal() === action &&
                head.expanded() != false && head.eligible(entry)) action.run()
        }
    }
}
