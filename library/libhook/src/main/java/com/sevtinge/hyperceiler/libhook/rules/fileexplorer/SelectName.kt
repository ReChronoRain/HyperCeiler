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
package com.sevtinge.hyperceiler.libhook.rules.fileexplorer

import android.widget.TextView
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.common.utils.PrefsBridge
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import java.lang.reflect.Modifier

object SelectName : BaseHook() {
    override fun init() {
        // OS4's grid and document grid inflate their own labels. FileListItemWithFav
        // and NewFileListItem already run the base FileListItem inflation callback.
        val layouts = listOf(
            "FileListItem" to "mFileNameTextView",
            "FileGridItem" to "mFileNameTextView",
            "DocsGridItemWithFav" to "mFileNameTextView",
            // RecentAdapter's list and grid delegates use separate views on OS4.
            "ListItemView" to "mFileName",
            "GridItemView" to "mFileName"
        )
        for ((name, fieldName) in layouts) {
            try {
                install("com.android.fileexplorer.view.$name", fieldName)
            } catch (failure: Exception) {
                XposedLog.w(TAG, "Skipping unsupported filename layout $name", failure)
            } catch (failure: LinkageError) {
                XposedLog.w(TAG, "Skipping unavailable filename layout $name", failure)
            }
        }
    }

    private fun install(name: String, fieldName: String) {
        val owner = findClassIfExists(name) ?: return
        val inflate = owner.getDeclaredMethod("onFinishInflate")
        if (Modifier.isStatic(inflate.modifiers) || inflate.returnType != Void.TYPE) return
        val field = owner.getDeclaredField(fieldName)
        if (Modifier.isStatic(field.modifiers) || !TextView::class.java.isAssignableFrom(field.type)) return
        field.isAccessible = true
        inflate.createAfterHook { param ->
            if (param.hasThrowable) return@createAfterHook
            val label = field.get(param.thisObject) as? TextView ?: return@createAfterHook
            // Leave the ROM's original wrapping/selection policy alone for disabled options.
            if (PrefsBridge.getBoolean("file_explorer_can_selectable")) label.setTextIsSelectable(true)
            if (PrefsBridge.getBoolean("file_explorer_is_single_line")) label.isSingleLine = true
        }
    }
}
