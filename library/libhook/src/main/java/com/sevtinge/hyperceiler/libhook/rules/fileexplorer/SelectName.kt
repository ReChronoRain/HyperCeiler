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
        // 普通网格与文档网格各自绑定文件名。收藏列表和新版列表沿用 FileListItem，避免重复注册。
        val layouts = listOf(
            "FileListItem" to "mFileNameTextView",
            "FileGridItem" to "mFileNameTextView",
            "DocsGridItemWithFav" to "mFileNameTextView",
            // 澎湃 OS 4 的「最近」页在列表和网格里使用另一组标题控件。
            "ListItemView" to "mFileName",
            "GridItemView" to "mFileName"
        )
        for ((name, fieldName) in layouts) {
            try {
                install("com.android.fileexplorer.view.$name", fieldName)
            } catch (failure: Exception) {
                XposedLog.w(TAG, "跳过不兼容的文件名布局 $name", failure)
            } catch (failure: LinkageError) {
                XposedLog.w(TAG, "跳过无法加载的文件名布局 $name", failure)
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
            // 两个开关独立生效。关闭的一项沿用原布局，避免覆盖多行或原生选择行为。
            if (PrefsBridge.getBoolean("file_explorer_can_selectable")) label.setTextIsSelectable(true)
            if (PrefsBridge.getBoolean("file_explorer_is_single_line")) label.isSingleLine = true
        }
    }
}
