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
package com.sevtinge.hyperceiler.libhook.rules.subscreencenter

import org.w3c.dom.Element

/** Overrides are independent of the ROM's current list and survive registry updates. */
internal data class MusicSelection(
    val enabled: Set<String> = emptySet(),
    val disabled: Set<String> = emptySet(),
) {
    fun allows(pkg: String, stock: Boolean) = pkg !in disabled && (stock || pkg in enabled)

    fun change(pkg: String, allow: Boolean) = if (allow) {
        MusicSelection(enabled + pkg, disabled - pkg)
    } else {
        MusicSelection(enabled - pkg, disabled + pkg)
    }

    fun packages(stock: Collection<String>) = (stock.toSet() + enabled) - disabled
}

/** The registry predicate is shared with notification handling on other threads. */
internal class MediaEventScope {
    private val player = ThreadLocal<String>()

    fun matches(pkg: String?): Boolean = pkg != null && pkg == player.get()

    fun <T> withPlayer(pkg: String?, action: () -> T): T {
        val previous = player.get()
        if (pkg.isNullOrBlank()) player.remove() else player.set(pkg)
        return try {
            action()
        } finally {
            if (previous == null) player.remove() else player.set(previous)
        }
    }
}

internal object MusicTemplate {
    // Retain the real controller package, the user switches and the stock persistence logic.
    fun patch(root: Element): Boolean {
        val functions = root.getElementsByTagName("Function")
        for (i in 0 until functions.length) {
            val function = functions.item(i) as Element
            if (function.getAttribute("name") != "onLyricAppChange") continue
            val commands = function.getElementsByTagName("VariableCommand")
            for (j in 0 until commands.length) {
                val command = commands.item(j) as Element
                if (command.getAttribute("name") != "lyricAppPkgSupported") continue
                val expression = command.getAttribute("expression")
                if (!expression.contains("@lyricAppPkgNow") || !expression.contains("eqs(")) continue
                command.setAttribute("expression", "1")
                return true
            }
        }
        return false
    }
}
