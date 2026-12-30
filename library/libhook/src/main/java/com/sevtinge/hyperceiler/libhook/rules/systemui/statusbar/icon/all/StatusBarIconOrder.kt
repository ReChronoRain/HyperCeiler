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
package com.sevtinge.hyperceiler.libhook.rules.systemui.statusbar.icon.all

import android.content.Context
import android.provider.Settings
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreHyperOSVersion
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.afterHookConstructor
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldOrNull

/**
 * Reorders status bar icon slots to move hidden icons forward or apply a custom slot order.
 */
object StatusBarIconOrder : BaseHook() {
    private const val KEY_AUTO_FRONT_HIDDEN = "system_ui_status_bar_auto_front_hidden_icons"
    private const val KEY_CUSTOM_ORDER = "system_ui_status_bar_custom_icon_order"

    private const val CLASS_ICON_LIST_FACTORY =
        "com.android.systemui.statusbar.dagger.CentralSurfacesDependenciesModule_ProvideStatusBarIconListFactory"
    private const val CLASS_ICON_LIST_UI = "com.android.systemui.statusbar.phone.ui.StatusBarIconList"
    private const val CLASS_ICON_LIST_LEGACY = "com.android.systemui.statusbar.phone.StatusBarIconList"
    private const val CLASS_ICON_MANAGER_UTILS = "com.android.systemui.statusbar.phone.MiuiIconManagerUtils"

    private const val METHOD_PROVIDE_ICON_LIST = "provideStatusBarIconList"
    private const val FIELD_SLOTS = "mSlots"
    private const val FIELD_NAME = "mName"
    private const val FIELD_RIGHT_BLOCK_LIST = "RIGHT_BLOCK_LIST"

    private const val SETTING_HIDE_SLOT_NAME = "status_bar_hide_icon_slot_name"
    private const val SETTING_ICON_BLACKLIST = "icon_blacklist"
    private const val DEFAULT_HIDE_SLOT_NAME =
        "alarm_clock,phone,pad,pc,tv,car,sound_box,glasses,camera"

    override fun init() {
        if (isMoreHyperOSVersion(4f)) {
            val factoryClass = loadClassOrNull(CLASS_ICON_LIST_FACTORY) ?: return
            factoryClass.findMethodOrNull { name(METHOD_PROVIDE_ICON_LIST) }
                ?.createAfterHook { param ->
                    val context = param.args.firstOrNull() as? Context
                    reorderSlots(param.result, context)
                }
            return
        }

        val iconListClass = loadClassOrNull(CLASS_ICON_LIST_UI)
            ?: loadClassOrNull(CLASS_ICON_LIST_LEGACY)
            ?: return
        iconListClass.afterHookConstructor(Array<String>::class.java) { param ->
            reorderSlots(param.thisObject, null)
        }
    }

    private fun reorderSlots(iconList: Any?, context: Context?) {
        val rawSlots = iconList?.getObjectFieldOrNull(FIELD_SLOTS) as? MutableList<*> ?: return
        if (rawSlots.size <= 1) return

        val autoFront = PrefsBridge.getBoolean(KEY_AUTO_FRONT_HIDDEN)
        val customOrder = parseSlotNames(PrefsBridge.getString(KEY_CUSTOM_ORDER, ""))
        if (!autoFront && customOrder.isEmpty()) return

        var working: List<Any?> = ArrayList(rawSlots)
        if (autoFront) {
            working = moveHiddenFirst(working, collectHiddenSlots(context))
        }
        if (customOrder.isNotEmpty()) {
            working = applyCustomOrder(working, customOrder)
        }
        if (working.size != rawSlots.size || working == rawSlots) return

        // Mutate mSlots in place so mViewOnlySlots keeps wrapping the same list instance.
        @Suppress("UNCHECKED_CAST")
        val mutableSlots = rawSlots as MutableList<Any?>
        working.forEachIndexed { index, slot -> mutableSlots[index] = slot }
    }

    private fun collectHiddenSlots(context: Context?): Set<String> {
        val hidden = HashSet<String>()
        val utilsClass = loadClassOrNull(CLASS_ICON_MANAGER_UTILS)
        if (utilsClass != null) {
            val blockList = runCatching {
                BaseHook.getStaticObjectField(utilsClass, FIELD_RIGHT_BLOCK_LIST) as? List<*>
            }.getOrNull()
            blockList?.forEach { entry ->
                val name = entry as? String
                if (!name.isNullOrBlank()) hidden.add(name)
            }
        }
        if (context != null) {
            addSettingSlots(context, SETTING_HIDE_SLOT_NAME, DEFAULT_HIDE_SLOT_NAME, hidden)
            addSettingSlots(context, SETTING_ICON_BLACKLIST, null, hidden)
        }
        return hidden
    }

    private fun addSettingSlots(
        context: Context,
        key: String,
        fallback: String?,
        out: MutableSet<String>
    ) {
        val raw = runCatching {
            val resolver = context.contentResolver
            if (key == SETTING_ICON_BLACKLIST) {
                Settings.Secure.getString(resolver, key)
            } else {
                Settings.System.getString(resolver, key)
            }
        }.getOrNull()
        out.addAll(parseSlotNames(raw ?: fallback))
    }

    private fun parseSlotNames(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        for (part in raw.split(',', '，')) {
            val name = part.trim()
            if (name.isNotEmpty()) seen.add(name)
        }
        return seen.toList()
    }

    private fun moveHiddenFirst(slots: List<Any?>, hiddenSlots: Set<String>): List<Any?> {
        if (hiddenSlots.isEmpty()) return slots
        val hidden = ArrayList<Any?>()
        val visible = ArrayList<Any?>()
        for (slot in slots) {
            val name = slotName(slot)
            if (name != null && name in hiddenSlots) {
                hidden.add(slot)
            } else {
                visible.add(slot)
            }
        }
        hidden.addAll(visible)
        return hidden
    }

    private fun applyCustomOrder(slots: List<Any?>, customOrder: List<String>): List<Any?> {
        val targetSet = customOrder.toSet()
        val unlisted = ArrayList<Any?>()
        val buckets = HashMap<String, ArrayList<Any?>>()
        for (slot in slots) {
            val name = slotName(slot)
            if (name != null && name in targetSet) {
                buckets.getOrPut(name) { ArrayList() }.add(slot)
            } else {
                unlisted.add(slot)
            }
        }
        for (name in customOrder) {
            buckets[name]?.let { unlisted.addAll(it) }
        }
        return unlisted
    }

    private fun slotName(slot: Any?): String? {
        return slot?.getObjectFieldOrNull(FIELD_NAME) as? String
    }
}
