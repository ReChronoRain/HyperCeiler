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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter.sidebar

import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createBeforeHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

/** Unlocks the maximum pinned freeform app count in the global sidebar editor. */
object UnlockSidebarAppLimit : BaseHook() {
    private const val EDIT_ACTIVITY_CLASS = "com.miui.dock.edit.DockAppEditActivity"
    private const val CANDIDATE_ADAPTER_CLASS = "com.miui.dock.edit.a"
    private const val SELECTED_ADAPTER_CLASS = "com.miui.dock.edit.b"
    private const val STOCK_MAX_APPS = 10

    override fun useDexKit() = true

    private var setCanAddMethod: Method? = null
    private var addClickMethod: Method? = null
    private val pendingTail = ThreadLocal<List<Any?>?>()

    override fun initDexKit(): Boolean {
        setCanAddMethod = optionalMember("DockEditSetCanAdd") {
            it.findMethod {
                matcher {
                    declaredClass = CANDIDATE_ADAPTER_CLASS
                    returnType = "void"
                    paramTypes = listOf("boolean")
                }
            }.singleOrNull()
        }
        addClickMethod = optionalMember("DockEditOnAddClick") {
            it.findMethod {
                matcher {
                    declaredClass = EDIT_ACTIVITY_CLASS
                    returnType = "void"
                    paramCount = 3
                    addUsingString("icon", StringMatchType.Equals)
                }
            }.singleOrNull()
        }
        return true
    }

    override fun init() {
        val selectedAdapterClass = findClassIfExists(SELECTED_ADAPTER_CLASS) ?: return
        val editActivityClass = findClassIfExists(EDIT_ACTIVITY_CLASS) ?: return
        val listFieldName = selectedAdapterClass.declaredFields
            .firstOrNull { List::class.java.isAssignableFrom(it.type) }
            ?.name ?: return
        val adapterFieldName = editActivityClass.declaredFields
            .firstOrNull { it.type == selectedAdapterClass }
            ?.name ?: return

        hookSelectedCount(selectedAdapterClass, listFieldName)
        hookSetCanAdd()
        hookAddClick(adapterFieldName, listFieldName)
    }

    private fun hookSelectedCount(selectedAdapterClass: Class<*>, listFieldName: String) {
        val getItemCountMethod = selectedAdapterClass.declaredMethods
            .firstOrNull { it.name == "getItemCount" && it.parameterCount == 0 } ?: return
        getItemCountMethod.createAfterHook { param ->
            val selectedList = getObjectField(param.thisObject, listFieldName) as? List<*>
            if (selectedList != null) {
                val baseCount = param.result as? Int ?: STOCK_MAX_APPS
                param.result = maxOf(baseCount, selectedList.size)
            }
        }
    }

    private fun hookSetCanAdd() {
        setCanAddMethod?.createBeforeHook { param ->
            param.args[0] = true
        }
    }

    private fun hookAddClick(adapterFieldName: String, listFieldName: String) {
        addClickMethod?.createHook {
            before { param ->
                val selectedList = resolveSelectedList(param.thisObject, adapterFieldName, listFieldName)
                if (selectedList != null && selectedList.size >= STOCK_MAX_APPS) {
                    val item = param.args.getOrNull(2)
                    if (item != null && selectedList.contains(item)) {
                        param.result = null
                    } else {
                        stashTail(selectedList)
                    }
                }
            }
            after { param ->
                val savedTail = pendingTail.get()
                if (savedTail != null) {
                    pendingTail.remove()
                    restoreTail(param.thisObject, adapterFieldName, listFieldName, savedTail)
                }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun resolveSelectedList(
        activity: Any?,
        adapterFieldName: String,
        listFieldName: String
    ): MutableList<Any?>? {
        if (activity == null) return null
        val adapter = getObjectField(activity, adapterFieldName) ?: return null
        return getObjectField(adapter, listFieldName) as? MutableList<Any?>
    }

    private fun stashTail(selectedList: MutableList<Any?>) {
        val keepCount = STOCK_MAX_APPS - 1
        val tail = selectedList.subList(keepCount, selectedList.size)
        pendingTail.set(ArrayList(tail))
        tail.clear()
    }

    private fun restoreTail(
        activity: Any?,
        adapterFieldName: String,
        listFieldName: String,
        savedTail: List<Any?>
    ) {
        if (activity == null) return
        val adapter = getObjectField(activity, adapterFieldName) ?: return
        val selectedList = resolveSelectedList(activity, adapterFieldName, listFieldName) ?: return
        val insertIndex = (STOCK_MAX_APPS - 1).coerceAtMost(selectedList.size)
        selectedList.addAll(insertIndex, savedTail)
        callMethod(adapter, "notifyDataSetChanged")
    }
}
