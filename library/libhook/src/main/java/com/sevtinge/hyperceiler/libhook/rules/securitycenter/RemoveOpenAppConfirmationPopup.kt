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
package com.sevtinge.hyperceiler.libhook.rules.securitycenter

import android.annotation.SuppressLint
import android.widget.TextView
import com.sevtinge.hyperceiler.libhook.base.BaseHook
import io.github.lingqiqi5211.ezhooktool.core.findMethod
import io.github.lingqiqi5211.ezhooktool.core.loadClass
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.util.Locale

class RemoveOpenAppConfirmationPopup : BaseHook() {
    @Volatile
    private var acceptResId = -1

    @Volatile
    private var cachedLocale: Locale? = null

    @Volatile
    private var cachedAcceptText: String? = null

    @SuppressLint("DiscouragedApi")
    private fun getAcceptText(textView: TextView): String? {
        val context = textView.context ?: return null
        val res = context.resources ?: return null
        var resId = acceptResId
        if (resId == -1) {
            val pkg = context.packageName
            val resolved = res.getIdentifier("button_text_accept", "string", pkg)
            if (resolved != 0 || pkg == "com.miui.securitycenter") {
                acceptResId = resolved
            }
            resId = resolved
        }
        if (resId == 0) return null

        val locale = res.configuration.locales.get(0)
        val cached = cachedAcceptText
        if (cached != null && locale == cachedLocale) {
            return cached
        }
        val text = runCatching { res.getString(resId) }.getOrNull() ?: return null
        cachedAcceptText = text
        cachedLocale = locale
        return text
    }

    @SuppressLint("DiscouragedApi")
    override fun init() {
        loadClass("android.widget.TextView")
            .findMethod { name("setText"); parameterTypes(CharSequence::class.java) }
            .createHook {
                after {
                    val text = it.args.firstOrNull() as? CharSequence ?: return@after
                    val textView = it.thisObject as TextView
                    val acceptText = getAcceptText(textView) ?: return@after
                    if (text.length == acceptText.length && text.contentEquals(acceptText)) {
                        textView.performClick()
                    }
                }
            }
    }
}
