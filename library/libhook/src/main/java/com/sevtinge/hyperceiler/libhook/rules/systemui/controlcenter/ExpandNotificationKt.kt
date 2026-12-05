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

import android.view.View
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.callMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.findAllMethods
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getBooleanFieldOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull
import java.util.Collections
import java.util.WeakHashMap

object ExpandNotificationKt : BaseHook() {
    private const val HEADS_UP_EXPAND_DELAY_MS = 60L

    @Volatile
    private var mPkg: Set<String> = emptySet()

    private val mPendingHeadsUpExpand = Collections.synchronizedMap(WeakHashMap<View, Runnable>())

    private val mExpandNotificationRowClass by lazy {
        loadClass("com.android.systemui.statusbar.notification.row.ExpandableNotificationRow")
    }

    override fun init() {
        mPkg = PrefsBridge.getStringSet("system_ui_control_center_expand_notification")
        if (mPkg.isEmpty()) return

        registerHotReloadCleanup {
            synchronized(mPendingHeadsUpExpand) {
                for ((row, task) in mPendingHeadsUpExpand) {
                    row.removeCallbacks(task)
                }
                mPendingHeadsUpExpand.clear()
            }
        }

        // 1. 通知栏展开：直接拦截 RowAppearanceCoordinator 下发的 setSystemExpanded(false)
        mExpandNotificationRowClass.findAllMethods { name("setSystemExpanded") }
            .filter { it.parameterCount == 1 && it.parameterTypes[0] == Boolean::class.javaPrimitiveType }
            .forEach { method ->
                method.createBeforeHook { param ->
                    val expanded = param.args[0] as? Boolean ?: return@createBeforeHook
                    if (!expanded && shouldAutoExpandInShade(param.thisObject)) {
                        param.args[0] = true
                    }
                }
            }

        // 兼容部分未调用 setSystemExpanded 或后续重设的场景
        mExpandNotificationRowClass.findAllMethods { name("setFeedbackIcon") }
            .forEach { method ->
                method.createBeforeHook { param ->
                    val row = param.thisObject
                    if (shouldAutoExpandInShade(row) && row.getBooleanFieldOrNull("mIsSystemExpanded") != true) {
                        row.callMethodOrNull("setSystemExpanded", true)
                    }
                }
            }

        // 锁屏期间到达的通知在解锁进入通知栏时补做自动展开
        mExpandNotificationRowClass.findAllMethods { name("setOnKeyguard") }
            .filter { it.parameterCount == 1 && it.parameterTypes[0] == Boolean::class.javaPrimitiveType }
            .forEach { method ->
                method.createAfterHook { param ->
                    val onKeyguard = param.args[0] as? Boolean ?: return@createAfterHook
                    val row = param.thisObject
                    if (!onKeyguard &&
                        row.getBooleanFieldOrNull("mHasUserChangedExpansion") != true &&
                        row.getBooleanFieldOrNull("mIsSystemExpanded") != true &&
                        shouldAutoExpandInShade(row)
                    ) {
                        row.callMethodOrNull("setSystemExpanded", true)
                    }
                }
            }

        // 2. 悬浮通知（Heads-Up）展开：同时监听 setHeadsUp 与 setPinnedStatus/setPinned，
        // 并保证幂等展开（仅在 isPinned() && !mExpandedWhenPinned 时触发），
        // 避免重复调用或未 pinned 时 toggleExpansionState 反而把已展开的通知折叠回去。
        mExpandNotificationRowClass.findAllMethods { name("setHeadsUp") }
            .filter { it.parameterCount == 1 && it.parameterTypes[0] == Boolean::class.javaPrimitiveType }
            .forEach { method ->
                method.createAfterHook { param ->
                    val showHeadsUp = param.args[0] as? Boolean ?: return@createAfterHook
                    val notifyRow = param.thisObject as? View ?: return@createAfterHook
                    if (showHeadsUp) {
                        scheduleHeadsUpExpandIfTarget(notifyRow)
                    } else {
                        cancelPendingHeadsUpExpand(notifyRow)
                    }
                }
            }

        mExpandNotificationRowClass.findAllMethods { name("setPinnedStatus") }
            .filter { it.parameterCount == 1 }
            .forEach { method ->
                method.createAfterHook { param ->
                    val notifyRow = param.thisObject as? View ?: return@createAfterHook
                    val isPinned = param.args[0]?.callMethodOrNull("isPinned") as? Boolean == true
                    if (isPinned) {
                        scheduleHeadsUpExpandIfTarget(notifyRow)
                    } else {
                        cancelPendingHeadsUpExpand(notifyRow)
                    }
                }
            }

        // 兼容 Android 15 及更早版本的 setPinned(boolean)
        mExpandNotificationRowClass.findAllMethods { name("setPinned") }
            .filter { it.parameterCount == 1 && it.parameterTypes[0] == Boolean::class.javaPrimitiveType }
            .forEach { method ->
                method.createAfterHook { param ->
                    val notifyRow = param.thisObject as? View ?: return@createAfterHook
                    val isPinned = param.args[0] as? Boolean == true
                    if (isPinned) {
                        scheduleHeadsUpExpandIfTarget(notifyRow)
                    } else {
                        cancelPendingHeadsUpExpand(notifyRow)
                    }
                }
            }
    }

    private fun shouldAutoExpandInShade(row: Any): Boolean {
        if (row.getBooleanFieldOrNull("mOnKeyguard") == true) return false
        if (row.getBooleanFieldOrNull("mIsSummaryWithChildren") == true) return false
        val pkgName = resolvePackageName(row) ?: return false
        return mPkg.contains(pkgName)
    }

    private fun scheduleHeadsUpExpandIfTarget(notifyRow: View) {
        if (notifyRow.getBooleanFieldOrNull("mOnKeyguard") == true) return
        if (notifyRow.getBooleanFieldOrNull("mIsSummaryWithChildren") == true) return
        val pkgName = resolvePackageName(notifyRow) ?: return
        if (!mPkg.contains(pkgName)) return

        cancelPendingHeadsUpExpand(notifyRow)
        val task = Runnable {
            mPendingHeadsUpExpand.remove(notifyRow)
            if (!notifyRow.isAttachedToWindow) return@Runnable
            if (notifyRow.getBooleanFieldOrNull("mOnKeyguard") == true) return@Runnable
            if (notifyRow.getBooleanFieldOrNull("mIsSummaryWithChildren") == true) return@Runnable
            if (notifyRow.callMethodOrNull("isPinned") as? Boolean != true) return@Runnable
            if (notifyRow.getBooleanFieldOrNull("mExpandedWhenPinned") == true) return@Runnable
            if (notifyRow.callMethodOrNull("isExpandable") as? Boolean == false) return@Runnable

            val listener = notifyRow.getObjectFieldOrNull("mExpandClickListener") as? View.OnClickListener
                ?: notifyRow.callMethodOrNull("getExpandClickListener") as? View.OnClickListener
                ?: return@Runnable
            listener.onClick(notifyRow)
        }
        mPendingHeadsUpExpand[notifyRow] = task
        notifyRow.postDelayed(task, HEADS_UP_EXPAND_DELAY_MS)
    }

    private fun cancelPendingHeadsUpExpand(notifyRow: View) {
        mPendingHeadsUpExpand.remove(notifyRow)?.let { notifyRow.removeCallbacks(it) }
    }

    private fun resolvePackageName(row: Any): String? {
        val entry = row.getObjectFieldOrNull("mEntry")
            ?: runCatching { row.callMethodOrNull("getEntryLegacy") }.getOrNull()
            ?: runCatching { row.callMethodOrNull("getEntry") }.getOrNull()
        val sbn = entry?.getObjectFieldOrNull("mSbn")
            ?: entry?.callMethodOrNull("getSbn")
            ?: runCatching {
                row.callMethodOrNull("getEntryAdapter")?.callMethodOrNull("getSbn")
            }.getOrNull()
        return sbn?.callMethodOrNull("getPackageName") as? String
    }
}
