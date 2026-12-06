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
package com.sevtinge.hyperceiler.libhook.rules.various.clipboard

import android.graphics.drawable.Drawable
import android.view.View
import android.view.View.OnClickListener
import android.widget.ImageView
import android.widget.PopupWindow
import android.widget.TextView
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.R
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import com.sevtinge.hyperceiler.libhook.utils.api.DeviceHelper.System.isMoreSmallVersion
import com.sevtinge.hyperceiler.libhook.utils.hookapi.tool.AppsTool
import io.github.lingqiqi5211.ezhooktool.core.callMethod
import io.github.lingqiqi5211.ezhooktool.core.callStaticMethod
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createAfterHook
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectField
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.getObjectFieldAs
import io.github.lingqiqi5211.ezhooktool.core.loadClassOrNull as findClassIfExists
import java.util.Collections
import java.util.WeakHashMap

class ClearClipboard {
    private data class PopupButtonState(
        val clipboardText: TextView,
        val addButton: ImageView,
        val addButtonIcon: Drawable?,
        val removeIcon: Drawable?
    )

    fun initLoader(classLoader: ClassLoader): Boolean {
        if (isMoreSmallVersion(200, 2f)) return true
        val popupClass = findClassIfExists("com.miui.inputmethod.InputMethodClipboardPhrasePopupView", classLoader)
            ?: return false
        createHook(popupClass, classLoader)
        return true
    }

    private fun createHook(popupClass: Class<*>, classLoader: ClassLoader) {
        val popupStates = Collections.synchronizedMap(WeakHashMap<Any, PopupButtonState>())
        BaseHook.registerHotReloadCleanup { popupStates.clear() }

        popupClass.findMethod { name("initPopupWindow") }
            .createAfterHook {
                val mPopWindow: PopupWindow = it.thisObject as PopupWindow
                val mClipboardText: TextView = it.thisObject.getObjectFieldAs("mClipboardText")

                val addButton = it.thisObject.getObjectFieldAs<ImageView>("addButton")
                val addButtonIcon: Drawable? = addButton.drawable
                val removeIcon: Drawable? = AppsTool.getModuleRes(addButton.context)
                    .getDrawable(R.drawable.ic_remove, addButton.context.theme)

                addButton.callMethod("setVisibility", 0)
                val onClickAddButton: OnClickListener =
                    addButton.callMethod("getListenerInfo")!!.getObjectFieldAs("mOnClickListener")
                addButton.setOnClickListener { self ->
                    XposedLog.d("use self OnClickListener")
                    if (!mClipboardText.isSelected) {
                        onClickAddButton.onClick(self)
                        return@setOnClickListener
                    }

                    XposedLog.d("clean Clipboard")
                    val mAllClipboardList = mPopWindow.getObjectFieldAs<ArrayList<*>>("mAllClipboardList")
                    mAllClipboardList.forEach { arg -> mPopWindow.callMethod("deleteSavedFile", arg) }
                    mAllClipboardList.clear()

                    mPopWindow.getObjectField("mInputMethodClipboardAdapter")?.callMethod("clearClipboardListItem")
                    findClassIfExists("com.miui.inputmethod.MiuiClipboardManager", classLoader)
                        ?.callStaticMethod(
                            "setClipboardModelList",
                            mPopWindow.getObjectField("mContext"),
                            mAllClipboardList
                        )
                    mPopWindow.callMethod(
                        "maybeChangeEmptyViewAndClearButtonState",
                        mPopWindow.getObjectField("mCurrentImeClipboardList")
                    )
                }
                addButton.setImageDrawable(removeIcon)

                popupStates[it.thisObject] = PopupButtonState(
                    clipboardText = mClipboardText,
                    addButton = addButton,
                    addButtonIcon = addButtonIcon,
                    removeIcon = removeIcon
                )
            }

        popupClass.findMethod { name("onClick"); parameterTypes(View::class.java) }
            .createAfterHook {
                val state = popupStates[it.thisObject] ?: return@createAfterHook
                if (state.clipboardText.isSelected) {
                    state.addButton.setImageDrawable(state.removeIcon)
                } else {
                    state.addButton.setImageDrawable(state.addButtonIcon)
                }
                state.addButton.callMethod("setVisibility", 0)
            }
    }
}
