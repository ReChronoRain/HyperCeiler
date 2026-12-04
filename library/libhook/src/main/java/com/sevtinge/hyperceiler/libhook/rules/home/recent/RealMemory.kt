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
package com.sevtinge.hyperceiler.libhook.rules.home.recent

import android.app.ActivityManager
import android.content.Context
import android.text.format.Formatter
import android.view.View
import android.widget.TextView
import android.os.LocaleList
import com.sevtinge.hyperceiler.common.log.XposedLog
import com.sevtinge.hyperceiler.libhook.appbase.mihome.HomeBaseHookNew
import com.sevtinge.hyperceiler.libhook.appbase.mihome.Version
import com.sevtinge.hyperceiler.libhook.utils.api.PropUtils.getProp
import io.github.lingqiqi5211.ezhooktool.core.findMethodOrNull
import io.github.lingqiqi5211.ezhooktool.core.java.Constructors
import io.github.lingqiqi5211.ezhooktool.xposed.dsl.createHook
import java.lang.reflect.Field
import java.lang.ref.WeakReference
import java.util.Locale

object RealMemory : HomeBaseHookNew() {
    private val DECIMAL_REGEX = Regex("\\d+\\.\\d+")

    @Version(isPad = true)
    fun initPadLoad() {
        val clazz = findClass("com.miui.home.recents.views.RecentsDecorations")
        initHook(clazz)
    }

    override fun initBase() {
        val clazz = findClass("com.miui.home.recents.views.RecentsContainer")
        initHook(clazz)
    }

    private fun resolveField(clazz: Class<*>, name: String): Field? {
        var cur: Class<*>? = clazz
        while (cur != null && cur != Any::class.java) {
            try {
                return cur.getDeclaredField(name).apply { isAccessible = true }
            } catch (_: NoSuchFieldException) {
                cur = cur.superclass
            }
        }
        return null
    }

    private fun initHook(clazz: Class<*>) {
        var cachedContext = WeakReference<Context>(null)
        var cachedActivityManager: ActivityManager? = null
        var memoryInfo1StringId = 0
        var memoryInfo2StringId = 0
        var cachedTotalMemLabel: String? = null
        var cachedTotalMemBytes = 0L
        var cachedLocales: LocaleList? = null
        val reusableMemoryInfo = ActivityManager.MemoryInfo()

        val txtMemoryInfo1Field = resolveField(clazz, "mTxtMemoryInfo1")
        val txtMemoryInfo2Field = resolveField(clazz, "mTxtMemoryInfo2")

        fun ensureContextState(ctx: Context) {
            if (cachedContext.get() !== ctx) {
                cachedContext = WeakReference(ctx)
                cachedActivityManager = ctx.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                memoryInfo1StringId = ctx.resources.getIdentifier(
                    "status_bar_recent_memory_info1",
                    "string",
                    "com.miui.home"
                )
                memoryInfo2StringId = ctx.resources.getIdentifier(
                    "status_bar_recent_memory_info2",
                    "string",
                    "com.miui.home"
                )
            }
        }

        fun resolveTotalMemLabel(ctx: Context, totalMemBytes: Long): String {
            val locales = ctx.resources.configuration.locales
            if (cachedTotalMemBytes == totalMemBytes && cachedLocales == locales) {
                cachedTotalMemLabel?.let { return it }
            }
            val totalMemStr = Formatter.formatFileSize(ctx, totalMemBytes)
            val totalMem = DECIMAL_REGEX.find(totalMemStr)?.value
            var extmMem = ""
            if (getProp("persist.miui.extm.enable") != "0") {
                val extmSize = getProp("persist.miui.extm.bdsize")
                try {
                    val number = extmSize.toDouble() / 1024.0
                    extmMem = "+" + String.format(Locale.US, "%.2f", number)
                } catch (e: NumberFormatException) {
                    XposedLog.e(TAG, lpparam.packageName, "Get extm size failed by: $e")
                }
            }
            return "$totalMem$extmMem GB".also {
                cachedTotalMemLabel = it
                cachedTotalMemBytes = totalMemBytes
                cachedLocales = locales
            }
        }

        clazz.apply {
            Constructors.find(this)
                .filterByParamCount(2)
                .firstOrNull()?.createHook {
                    after {
                        val ctx = it.args[0] as? Context ?: return@after
                        ensureContextState(ctx)
                    }
                } ?: XposedLog.e(TAG, lpparam.packageName, "Constructor not found")

            this.findMethodOrNull { name("refreshMemoryInfo") }?.createHook {
                before {
                    val target = it.thisObject
                    val ctx = (target as? View)?.context ?: cachedContext.get() ?: return@before
                    ensureContextState(ctx)
                    val activityManager = cachedActivityManager ?: return@before
                    if (memoryInfo1StringId == 0 || memoryInfo2StringId == 0) return@before

                    it.result = null
                    activityManager.getMemoryInfo(reusableMemoryInfo)
                    val totalMem = resolveTotalMemLabel(ctx, reusableMemoryInfo.totalMem)
                    val availMem = Formatter.formatFileSize(ctx, reusableMemoryInfo.availMem)

                    val txt1 = txtMemoryInfo1Field?.get(target) as? TextView
                    val txt2 = txtMemoryInfo2Field?.get(target) as? TextView
                    txt1?.text = ctx.getString(memoryInfo1StringId, availMem, totalMem)
                    txt2?.text = ctx.getString(memoryInfo2StringId, availMem, totalMem)
                }
            } ?: XposedLog.e(TAG, lpparam.packageName, "refreshMemoryInfo not found")
        }
    }
}
